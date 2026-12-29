package com.keiichi.medguidelines.ui.component

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.ai.Check
import com.keiichi.medguidelines.ai.LabReportReader
import com.keiichi.medguidelines.ai.LabScanDebugStore
import com.keiichi.medguidelines.ai.LabScanResult
import com.keiichi.medguidelines.ai.MedGemmaLabReader
import com.keiichi.medguidelines.data.FoundValue
import com.keiichi.medguidelines.data.LabItemSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale

/** 画面に出す 1 項目（[key] は [LabItemSpec.key]） */
data class LabScanItem(val key: String, val name: String, val unit: String)

/** MedGemma の確認をあきらめるまでの時間（初回のモデルの準備も含む） */
private const val VERIFY_TIMEOUT_MS = 120_000L

/** 写真読み取りの状態 */
private sealed interface ScanState {
    data object Idle : ScanState
    data object Running : ScanState
    /** ルールで読んだ値を表示しながら、MedGemma で確かめている */
    data class Checking(val result: LabScanResult) : ScanState
    data class Done(val result: LabScanResult) : ScanState
    data class Failed(val message: String) : ScanState
}

/** 項目ごとの枠と文字の色 */
private val itemColors = listOf(
    Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFF43A047), Color(0xFFFB8C00),
    Color(0xFF8E24AA), Color(0xFF00897B), Color(0xFF6D4C41), Color(0xFFD81B60),
)

/**
 * β版: 検査結果を撮影し、OCR とルールで値を読み（約 1 秒）、切り出した行の画像を MedGemma 2 で確かめる。
 * 値を読めたら [onFound] を呼ぶ（MedGemma で補えた値があれば、確認のあとにもう一度呼ぶ）。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LabPhotoScanCard(
    specs: List<LabItemSpec>,
    items: List<LabScanItem>,
    @StringRes description: Int,
    @StringRes button: Int = R.string.labScanButton,
    @StringRes unreadableMessage: Int = R.string.labScanUnreadable,
    /** 写真 1 枚につき 1 回、最初の [onFound] の直前に呼ぶ。前の値を消すのに使う */
    onNewReading: () -> Unit = {},
    /** 読めた項目（キーは [LabItemSpec.key]）。[FoundValue.value] は画面で使う単位にそろえた値 */
    onFound: (Map<String, FoundValue>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ScanState>(ScanState.Idle) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    val medGemma = rememberMedGemmaInstall()
    var scanJob by remember { mutableStateOf<Job?>(null) }

    val unreadable = stringResource(unreadableMessage)
    val failed = stringResource(R.string.labScanFailed)

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = pendingUri
        if (!saved || uri == null) {
            deletePhotos(context)
            return@rememberLauncherForActivityResult
        }
        state = ScanState.Running
        scanJob = scope.launch {
            var photoDeleted = false
            // デバッグ版だけ、写真と結果を残す（リリース版では何もしない）
            val debug = LabScanDebugStore.begin(context, uri, specs)
            var reported = false
            fun report(found: Map<String, FoundValue>) {
                if (!reported) onNewReading()
                reported = true
                onFound(found)
            }
            try {
                // 1 段目: OCR とルール（約 1 秒）。すぐに表示して入力欄にも反映する
                val first = LabReportReader.read(context, uri, specs)
                debug?.result("rules", first)
                if (first.found.isEmpty() && !first.medGemmaAvailable) {
                    state = ScanState.Failed(unreadable)
                    return@launch
                }
                if (first.found.isNotEmpty()) report(first.found)
                if (!first.medGemmaAvailable) {
                    state = ScanState.Done(first)
                    return@launch
                }
                // 2 段目: 切り出した行の画像を MedGemma で読んで確かめる
                state = ScanState.Checking(first)
                // 確認には切り出した画像だけを使う。中止したあとに次の写真を消さないよう、ここで消しておく
                deletePhotos(context)
                photoDeleted = true
                val checked = try {
                    withTimeout(VERIFY_TIMEOUT_MS) { LabReportReader.verify(context, first, specs) }
                } catch (e: TimeoutCancellationException) {
                    debug?.error("medgemma", e)
                    state = ScanState.Done(first)
                    return@launch
                } catch (e: CancellationException) {
                    throw e // 中止した。画面の状態は中止ボタンが変えてある
                } catch (e: Exception) {
                    debug?.error("medgemma", e)
                    state = ScanState.Done(first)
                    return@launch
                }
                debug?.result("medgemma", checked)
                if (checked.fromMedGemma.isNotEmpty()) report(checked.found)
                state = if (checked.found.isEmpty()) ScanState.Failed(unreadable) else ScanState.Done(checked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debug?.error("read", e)
                state = ScanState.Failed(String.format(failed, e.message ?: e.toString()))
            } finally {
                // 検査結果の写真は端末にも残さない（デバッグ版は LabScanDebugStore が写しを持つ）
                if (!photoDeleted) deletePhotos(context)
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    enabled = state != ScanState.Running && state !is ScanState.Checking,
                    onClick = {
                        deletePhotos(context) // 前に途中で終わった分があれば消す
                        val dir = photoDir(context).apply { mkdirs() }
                        val file = File(dir, "lab_${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(
                            context, "${context.packageName}.fileprovider", file
                        )
                        pendingUri = uri
                        // 撮影している間に MedGemma を読み込む
                        scope.launch { MedGemmaLabReader.prewarm(context) }
                        takePicture.launch(uri)
                    }
                ) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(button))
                }
                if (state == ScanState.Running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LoadingIndicator(Modifier.size(32.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.labScanRunning), style = MaterialTheme.typography.bodySmall)
                    }
                } else if (state !is ScanState.Checking) {
                    MedGemmaInstallButton(medGemma.state, onInstall = medGemma.install, onDelete = medGemma.delete)
                }
            }
            MedGemmaDownloadProgress(medGemma.state, onCancel = medGemma.cancel)
            when (val s = state) {
                is ScanState.Checking -> ScanResultView(
                    s.result, items, checking = true,
                    onStopChecking = {
                        scanJob?.cancel()
                        state = if (s.result.found.isEmpty()) ScanState.Failed(unreadable) else ScanState.Done(s.result)
                    },
                )
                is ScanState.Done -> ScanResultView(s.result, items, checking = false)
                is ScanState.Failed -> Text(
                    s.message,
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.error
                )
                else -> Text(
                    stringResource(description),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ScanResultView(
    result: LabScanResult,
    items: List<LabScanItem>,
    checking: Boolean,
    onStopChecking: () -> Unit = {},
) {
    val colorOf = items.mapIndexed { i, item -> item.key to itemColors[i % itemColors.size] }.toMap()
    val warnColor = MaterialTheme.colorScheme.error
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (result.venous) {
            Text(
                "⚠ " + stringResource(R.string.labScanVenous),
                style = MaterialTheme.typography.bodyMedium,
                color = warnColor,
                fontWeight = FontWeight.Bold
            )
        }

        // 切り出した画像は浮かぶウィンドウで見せる。閉じても、ここからまた開ける
        result.strip?.let { strip ->
            // 同じ写真の MedGemma の確認が終わっても、閉じたウィンドウを開き直さない
            var imageOpen by remember(strip) { mutableStateOf(true) }
            if (imageOpen) {
                key(strip) {
                    FloatingZoomWindow(
                        aspectRatio = strip.width.toFloat() / strip.height,
                        onClose = { imageOpen = false },
                    ) { StripImage(result, strip, colorOf, checking) }
                }
            } else {
                OutlinedButton(onClick = { imageOpen = true }) {
                    Icon(Icons.Filled.ZoomIn, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.labScanOpenImage))
                }
            }
        }

        // 読んだ値の一覧。画像を閉じていても分かるように
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items.forEach { item ->
                val v = result.found[item.key] ?: return@forEach
                val confirmed = !checking && (item.key in result.fromMedGemma && !v.uncertain || result.checks[item.key] == Check.Confirmed)
                Text(
                    "${item.name} ${fmt(v.value)}" + (if (item.unit.isEmpty()) "" else " ${item.unit}") + (if (confirmed) " ✓" else ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorOf[item.key] ?: Color.Unspecified,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // 手書きで、読みがそろわなかった値
        items.forEach { item ->
            val v = result.found[item.key] ?: return@forEach
            if (!checking && v.uncertain && result.checks[item.key] != Check.Confirmed) {
                Text(
                    "⚠ ${item.name}: " + stringResource(R.string.labScanUncertain),
                    style = MaterialTheme.typography.bodySmall,
                    color = warnColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // MedGemma と食い違ったときだけ文字で知らせる
        items.forEach { item ->
            val message = when (val check = result.checks[item.key]) {
                is Check.Different -> stringResource(R.string.labScanDisagree, fmt(check.medGemmaValue))
                is Check.Replaced -> stringResource(R.string.labScanReplaced, fmt(check.ocrValue))
                else -> null
            }
            if (message != null && !checking) {
                Text(
                    "${item.name}: $message",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorOf[item.key] ?: warnColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (checking) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.labScanChecking),
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onStopChecking) { Text(stringResource(R.string.labScanStopChecking)) }
            }
        }
    }
}

/**
 * 関係する行だけを切り出した画像。値を読んだ行を枠で示す。
 * 左の「#番号」（MedGemma 用）は隠し、MedGemma で確かめた行にはその場所に ✓ を付ける。
 */
@Composable
private fun StripImage(result: LabScanResult, strip: Bitmap, colorOf: Map<String, Color>, checking: Boolean) {
    val okColor = Color(0xFF2E7D32)
    val warnColor = MaterialTheme.colorScheme.error
    val markPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
    }
    val image = remember(result.stripLarge, strip) { (result.stripLarge ?: strip).asImageBitmap() }
    Image(
        bitmap = image,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                drawContent()
                val scale = size.width / strip.width
                val numberWidth = LabReportReader.STRIP_NUMBER_WIDTH * scale
                drawRect(Color.White, size = Size(numberWidth, size.height))
                result.found.forEach { (key, v) ->
                    drawRect(
                        color = colorOf[key] ?: Color.Magenta,
                        topLeft = Offset(v.box.left * scale, v.box.top * scale),
                        size = Size((v.box.right - v.box.left) * scale, v.box.height * scale),
                        style = Stroke(width = 4f)
                    )
                    if (checking) return@forEach
                    val check = result.checks[key]
                    val (mark, color) = when {
                        v.uncertain && check != Check.Confirmed -> "!" to warnColor
                        key in result.fromMedGemma || check == Check.Confirmed -> "✓" to okColor
                        check is Check.Different -> "!" to warnColor
                        else -> return@forEach
                    }
                    markPaint.color = color.toArgb()
                    markPaint.textSize = minOf(numberWidth, v.box.height * scale) * 0.55f
                    val y = (v.box.top + v.box.bottom) / 2 * scale
                    drawContext.canvas.nativeCanvas.drawText(
                        mark, numberWidth / 2, y - (markPaint.ascent() + markPaint.descent()) / 2, markPaint
                    )
                }
            }
    )
}

private fun photoDir(context: android.content.Context) = File(context.cacheDir, "photos")

/** 撮影した検査結果の写真を消す（読み取りに使ったあとは要らない） */
private fun deletePhotos(context: android.content.Context) {
    photoDir(context).listFiles()?.forEach { it.delete() }
}

private fun fmt(value: Double?): String =
    value?.let { String.format(Locale.US, "%.3f", it).trimEnd('0').trimEnd('.') } ?: "—"
