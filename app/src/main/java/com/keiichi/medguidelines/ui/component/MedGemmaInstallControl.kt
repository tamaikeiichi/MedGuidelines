package com.keiichi.medguidelines.ui.component

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.ai.DownloadState
import com.keiichi.medguidelines.ai.MedGemmaDownloadWorker
import com.keiichi.medguidelines.ai.MedGemmaModelDownload
import com.keiichi.medguidelines.ai.formatGigabytes
import kotlinx.coroutines.launch

private val totalText = formatGigabytes(MedGemmaModelDownload.SIZE_BYTES)

/**
 * 「検査結果を撮影」の横に置く、MedGemma 2 を入れるボタン。
 * 押すと規約と容量を示して同意を求め、同意したらダウンロードする。入れたあとは削除ボタンになる。
 */
@Composable
fun MedGemmaInstallButton(state: DownloadState, onInstall: () -> Unit, onDelete: () -> Unit) {
    when (state) {
        is DownloadState.Installed -> TextButton(onClick = onDelete) {
            Text(stringResource(R.string.medGemmaDelete), style = MaterialTheme.typography.bodySmall)
        }
        is DownloadState.NotInstalled -> OutlinedButton(onClick = onInstall) {
            Text(
                if (state.partialBytes > 0) stringResource(R.string.medGemmaResume)
                else stringResource(R.string.medGemmaInstall)
            )
        }
        is DownloadState.Failed -> OutlinedButton(onClick = onInstall) {
            Text(stringResource(R.string.medGemmaRetry))
        }
        else -> Unit // 進み具合は [MedGemmaDownloadProgress] で出す
    }
}

/** ダウンロード中・確認中・失敗のときに、ボタンの下に出す */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MedGemmaDownloadProgress(state: DownloadState, onCancel: () -> Unit) {
    val total = MedGemmaModelDownload.SIZE_BYTES
    when (state) {
        is DownloadState.Downloading, is DownloadState.Waiting -> {
            val bytes = (state as? DownloadState.Downloading)?.bytes
                ?: (state as DownloadState.Waiting).partialBytes
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                LinearWavyProgressIndicator(
                    progress = { (bytes.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (state is DownloadState.Waiting) stringResource(R.string.medGemmaDownloadWaiting)
                        else stringResource(
                            R.string.medGemmaDownloading, formatGigabytes(bytes), totalText
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.medGemmaCancel)) }
                }
            }
        }
        is DownloadState.Verifying -> Row(
            Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LoadingIndicator(Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.medGemmaDownloadVerifying), style = MaterialTheme.typography.bodySmall)
        }
        is DownloadState.Failed -> Text(
            stringResource(
                when (state.reason) {
                    MedGemmaDownloadWorker.REASON_SPACE -> R.string.medGemmaFailedSpace
                    MedGemmaDownloadWorker.REASON_CORRUPT -> R.string.medGemmaFailedCorrupt
                    else -> R.string.medGemmaFailedNetwork
                }
            ),
            modifier = Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        else -> Unit
    }
}

/** ダウンロードの状態と、同意・削除の確認画面をまとめて扱う */
class MedGemmaInstallController(
    val state: DownloadState,
    val install: () -> Unit,
    val delete: () -> Unit,
    val cancel: () -> Unit,
)

@Composable
fun rememberMedGemmaInstall(): MedGemmaInstallController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    // 削除したあとは WorkManager の状態が変わらないので、自分で読み直す
    var refresh by remember { mutableIntStateOf(0) }
    val flow = remember(refresh) { MedGemmaModelDownload.state(context) }
    val state by flow.collectAsState(initial = DownloadState.NotInstalled(0))
    var askInstall by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }

    // 通知で進み具合を見られるように許可を求める。断られてもダウンロードはする
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { MedGemmaModelDownload.start(context) }

    fun startDownload() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else MedGemmaModelDownload.start(context)
    }

    if (askInstall) {
        val missing = MedGemmaModelDownload.missingSpaceBytes(context)
        AlertDialog(
            onDismissRequest = { askInstall = false },
            title = { Text(stringResource(R.string.medGemmaInstallTitle)) },
            text = {
                Column {
                    Text(stringResource(R.string.medGemmaInstallBody, totalText))
                    if (missing > 0) {
                        Text(
                            stringResource(R.string.medGemmaInstallNoSpace, formatGigabytes(missing)),
                            modifier = Modifier.padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    TextButton(onClick = { uriHandler.openUri(MedGemmaModelDownload.TERMS_URL) }) {
                        Text(stringResource(R.string.medGemmaTermsLink))
                    }
                    TextButton(onClick = { uriHandler.openUri(MedGemmaModelDownload.PROHIBITED_USE_URL) }) {
                        Text(stringResource(R.string.medGemmaProhibitedUseLink))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = missing == 0L,
                    onClick = {
                        askInstall = false
                        startDownload()
                    }
                ) { Text(stringResource(R.string.medGemmaAgreeAndDownload)) }
            },
            dismissButton = {
                TextButton(onClick = { askInstall = false }) { Text(stringResource(R.string.medGemmaCancel)) }
            }
        )
    }

    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            text = { Text(stringResource(R.string.medGemmaDeleteBody, totalText)) },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    scope.launch {
                        MedGemmaModelDownload.delete(context)
                        refresh++
                    }
                }) { Text(stringResource(R.string.medGemmaDeleteConfirm)) }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.medGemmaCancel)) }
            }
        )
    }

    return MedGemmaInstallController(
        state = state,
        install = { askInstall = true },
        delete = { askDelete = true },
        cancel = { MedGemmaModelDownload.cancel(context) },
    )
}
