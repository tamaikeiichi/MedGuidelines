package com.keiichi.medguidelines.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.FoundValue
import com.keiichi.medguidelines.data.LabItemSpec
import com.keiichi.medguidelines.data.LabRowExtractor
import com.keiichi.medguidelines.data.OcrRow
import com.keiichi.medguidelines.data.OcrWord
import com.keiichi.medguidelines.data.StripVerification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

/** MedGemma が画像で確かめた結果 */
sealed interface Check {
    /** ルールと同じ値だった */
    data object Confirmed : Check
    /** ルールと違う値を読んだ */
    data class Different(val medGemmaValue: Double) : Check
    /** MedGemma はこの項目を見つけられなかった */
    data object NotFound : Check
}

/** 読み取りの結果。まずルールだけで返し、MedGemma の確認が終わったら [checks] などを埋めて返し直す。 */
data class LabScanResult(
    /** 決まった値（キーは [LabItemSpec.key]）。[FoundValue.box] はストリップ画像の上の位置 */
    val found: Map<String, FoundValue>,
    /** 関係する行だけを写真から切り出し、番号を付けて縦に並べた画像（表示にも使う） */
    val strip: Bitmap?,
    val stripRows: List<OcrRow>,
    /** [stripRows] の各行が、ストリップ画像のどこにあるか */
    val stripRects: List<Box>,
    val medGemmaAvailable: Boolean,
    val checks: Map<String, Check> = emptyMap(),
    /** ルールでは見つからず、MedGemma の値を使った項目 */
    val fromMedGemma: Set<String> = emptySet(),
) {
    /** 画面で使う単位にそろえた値 */
    val values: Map<String, Double> get() = found.mapValues { it.value.value }
}

/**
 * 検査結果の写真を ML Kit の OCR（日本語・英語）で読み、ルール（[LabItemSpec]）で値を取り出す（約 1 秒）。
 * そのあと関係する行だけを切り出した画像を MedGemma 2 に読ませ、値を確かめる。
 */
object LabReportReader {
    private const val TAG = "LabReportReader"
    // 感熱紙の小さな字のため、写真はあまり縮小せずに OCR にかける
    private const val OCR_MAX_SIDE = 4096
    private const val STRIP_ROW_HEIGHT = 56
    /** ストリップ画像の左の「#番号」の幅。番号は MedGemma に行を示すためのもので、画面では ✓ に置き換える */
    const val STRIP_NUMBER_WIDTH = 72
    private const val STRIP_GAP = 8

    private val startsWithNumber = Regex("""^\W*\d""")

    private val japaneseRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    // 英語だけの OCR。日本語の OCR は下付きの ₂ ₃ などを「ょ」「」」のようなかなに読み違えるので、両方で読む
    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /** 1 段目: OCR とルールで読む。 */
    suspend fun read(context: Context, photo: Uri, specs: List<LabItemSpec>): LabScanResult =
        withContext(Dispatchers.Default) {
            val bitmap = LabPhotoLoader.load(context, photo, OCR_MAX_SIDE)

            val start = SystemClock.elapsedRealtime()
            val readings = coroutineScope {
                listOf(japaneseRecognizer, latinRecognizer)
                    .map { r -> async { recognize(r, bitmap) } }
                    .map { it.await() }
                    .map { text ->
                        val rows = LabRowExtractor.groupRows(words(text), medianAngle(text))
                        rows to LabRowExtractor.extract(rows, specs)
                    }
            }
            // 多く読めたほうを主にし、主で読めなかった項目はもう一方で補う
            val (rows, primary) = readings.maxBy { it.second.size }
            val others = readings.filter { it.first !== rows }
            val extraRows = mutableListOf<OcrRow>()
            val byRules = LinkedHashMap(primary)
            for ((otherRows, otherFound) in others) {
                for ((key, v) in otherFound) {
                    if (key in byRules) continue
                    byRules[key] = v
                    otherRows.firstOrNull { it.box == v.box }?.let { extraRows += it }
                }
            }
            Log.d(TAG, "ocr ${SystemClock.elapsedRealtime() - start}ms, ${rows.size} rows")

            // 主の OCR が項目名を落とした行（数字で始まる行）は、もう一方の OCR が同じ行を項目名つきで読めていればそちらを使う。
            // 項目名が分かれば、関係のない行（tHb など）を切り出さずに済む
            val labeled = rows.map { row ->
                if (!startsWithNumber.containsMatchIn(row.text)) return@map row
                others.flatMap { it.first }.firstOrNull { other ->
                    !startsWithNumber.containsMatchIn(other.text) &&
                        minOf(row.box.bottom, other.box.bottom) - maxOf(row.box.top, other.box.top) > row.box.height / 2
                } ?: row
            }
            val allRows = (labeled + extraRows).distinct().sortedBy { it.box.top }
            val chosenRows = byRules.values.mapNotNull { v -> allRows.firstOrNull { it.box == v.box } }
            val stripRows = StripVerification.candidateRows(allRows, chosenRows, specs)
            val (strip, rects) = buildStrip(bitmap, stripRows, page = allRows.map { it.box }.reduceOrNull(Box::union))

            LabScanResult(
                found = byRules.mapValues { (_, v) -> v.copy(box = stripRectOf(stripRows, rects, v.box) ?: v.box) },
                strip = strip,
                stripRows = stripRows,
                stripRects = rects,
                medGemmaAvailable = strip != null && MedGemmaLabReader.findModel(context) != null,
            )
        }

    /** 2 段目: ストリップ画像を MedGemma に読ませ、ルールの値を確かめる。ルールで見つからなかった項目は補う。 */
    suspend fun verify(context: Context, first: LabScanResult, specs: List<LabItemSpec>): LabScanResult {
        val strip = first.strip ?: return first
        if (!first.medGemmaAvailable) return first

        val start = SystemClock.elapsedRealtime()
        val output = MedGemmaLabReader.readBitmap(context, strip, StripVerification.prompt(first.stripRows.size, specs))
        Log.d(TAG, "medgemma ${SystemClock.elapsedRealtime() - start}ms")
        val byMedGemma = StripVerification.interpret(output, first.stripRows, specs)

        val checks = mutableMapOf<String, Check>()
        val filled = mutableMapOf<String, FoundValue>()
        for (key in specs.map { it.key }.distinct()) {
            val rule = first.found[key]
            val mg = byMedGemma[key]
            when {
                // MedGemma だけが読んだ値は、その行の OCR の結果に同じ数値があるときだけ使う
                // （実機で、関係ない行から「43」を作って答えたことがある）
                rule == null && mg != null && StripVerification.printedInRow(mg) ->
                    filled[key] = mg.copy(box = stripRectOf(first.stripRows, first.stripRects, mg.box) ?: mg.box)
                rule == null -> Unit
                mg == null -> checks[key] = Check.NotFound
                // 行の番号は MedGemma がよく取り違える（実機で pO2 と pCO2）ので、値で照らし合わせる
                same(rule.value, mg.value) -> checks[key] = Check.Confirmed
                // 別の項目の値を答えたときは取り違えなので、警告は出さず ✓ も付けない
                first.found.any { (other, v) -> other != key && same(v.value, mg.value) } -> checks[key] = Check.NotFound
                else -> checks[key] = Check.Different(mg.value)
            }
        }
        return first.copy(found = first.found + filled, checks = checks, fromMedGemma = filled.keys)
    }

    private fun same(a: Double, b: Double) = abs(a - b) <= 1e-6 * maxOf(1.0, abs(a))

    // --- ストリップ画像 ---

    /** 元の写真での行の位置 → ストリップ画像での位置 */
    private fun stripRectOf(stripRows: List<OcrRow>, rects: List<Box>, rowBox: Box): Box? =
        stripRows.indexOfFirst { it.box == rowBox }.takeIf { it >= 0 }?.let { rects[it] }

    /** 行を写真から切り出し、高さをそろえて縦に並べる。左に #番号 を書く。 */
    private fun buildStrip(photo: Bitmap, rows: List<OcrRow>, page: Box?): Pair<Bitmap?, List<Box>> {
        if (rows.isEmpty() || page == null) return null to emptyList()
        // 横は用紙の文字のある範囲いっぱいに切り出す。OCR が項目名を落とした行（「88.0 mmHg」だけ）でも、
        // 画像には項目名が写るので MedGemma が読める
        val crops = rows.map { row ->
            val pad = row.box.height * 0.35f
            Rect(
                (page.left - pad).toInt().coerceAtLeast(0),
                (row.box.top - pad).toInt().coerceAtLeast(0),
                (page.right + pad).toInt().coerceAtMost(photo.width),
                (row.box.bottom + pad).toInt().coerceAtMost(photo.height),
            )
        }
        val widths = crops.map { it.width() * STRIP_ROW_HEIGHT / it.height().coerceAtLeast(1) }
        val width = STRIP_NUMBER_WIDTH + widths.max()
        val height = rows.size * (STRIP_ROW_HEIGHT + STRIP_GAP)
        val strip = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        canvas.drawColor(android.graphics.Color.WHITE)
        val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = STRIP_ROW_HEIGHT * 0.55f
            typeface = Typeface.DEFAULT_BOLD
        }
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val linePaint = Paint().apply { color = android.graphics.Color.LTGRAY; strokeWidth = 2f }
        val rects = crops.mapIndexed { i, crop ->
            val top = i * (STRIP_ROW_HEIGHT + STRIP_GAP)
            canvas.drawText("#${i + 1}", 8f, top + STRIP_ROW_HEIGHT * 0.7f, numberPaint)
            val dest = RectF(
                STRIP_NUMBER_WIDTH.toFloat(), top.toFloat(),
                (STRIP_NUMBER_WIDTH + widths[i]).toFloat(), (top + STRIP_ROW_HEIGHT).toFloat()
            )
            canvas.drawBitmap(photo, crop, dest, bitmapPaint)
            canvas.drawLine(0f, dest.bottom + STRIP_GAP / 2f, width.toFloat(), dest.bottom + STRIP_GAP / 2f, linePaint)
            Box(dest.left, dest.top, dest.right, dest.bottom)
        }
        return strip to rects
    }

    // --- OCR ---

    private suspend fun recognize(recognizer: TextRecognizer, bitmap: Bitmap): Text = suspendCancellableCoroutine { cont ->
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    private fun words(text: Text): List<OcrWord> =
        text.textBlocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { e ->
            e.boundingBox?.let { r ->
                OcrWord(e.text, Box(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()))
            }
        }

    /** 写真の傾き。ML Kit が返す行の角度の中央値。 */
    private fun medianAngle(text: Text): Float {
        val angles = text.textBlocks.flatMap { it.lines }.map { it.angle }.sorted()
        return if (angles.isEmpty()) 0f else angles[angles.size / 2]
    }
}
