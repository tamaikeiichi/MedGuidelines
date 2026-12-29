package com.keiichi.medguidelines.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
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
import com.keiichi.medguidelines.data.HandwritingRegion
import com.keiichi.medguidelines.data.HandwrittenVote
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
import kotlin.math.roundToInt

/** MedGemma が画像で確かめた結果 */
sealed interface Check {
    /** ルールと同じ値だった */
    data object Confirmed : Check
    /** ルールと違う値を読んだ */
    data class Different(val medGemmaValue: Double) : Check
    /** 手書きで、OCR の値（[ocrValue]）の代わりに MedGemma の値を使った */
    data class Replaced(val ocrValue: Double) : Check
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
    /** ルールでは見つからないか小数点などが落ちていて、MedGemma の値を使った項目 */
    val fromMedGemma: Set<String> = emptySet(),
    /** OCR ごとの生の行（デバッグ版で保存する） */
    val ocrReadings: Map<String, List<OcrRow>> = emptyMap(),
    /** [strip] と同じ内容の、拡大して見るための細かい画像 */
    val stripLarge: Bitmap? = null,
    /** 静脈血と書かれた血液ガスの用紙だった */
    val venous: Boolean = false,
    /** 手書き用の読み（デバッグ版で保存する） */
    val handwritingReadings: Map<String, List<String>> = emptyMap(),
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
    /** これより小さい画像は原寸だけで読む */
    private const val VARIANT_MIN_SIDE = 2400
    /** 縮小した画像の長辺 */
    private const val SMALL_SIDE = 1600
    private const val STRIP_ROW_HEIGHT = 56
    /** ストリップ画像の左の「#番号」の幅。番号は MedGemma に行を示すためのもので、画面では ✓ に置き換える */
    const val STRIP_NUMBER_WIDTH = 72
    private const val STRIP_GAP = 8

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
            val handwritten = specs.any { it.handwritten }

            val start = SystemClock.elapsedRealtime()
            // パソコンの画面を撮った写真は、原寸のままだと縞模様（モアレ）で小数点や「-」が消える。
            // 縮小した画像とぼかした画像では読めるので、何通りかに読んで行ごとに多数決する
            val images = variants(bitmap)
            val texts = coroutineScope {
                images.flatMap { (name, image) ->
                    listOf("japanese" to japaneseRecognizer, "latin" to latinRecognizer).map { (language, r) ->
                        async { Reading("$name-$language", recognize(r, image), bitmap.width.toFloat() / image.width) }
                    }
                }.map { it.await() }
            }
            val words = texts.map { words(it.text, it.scale) }
            val angle = medianAngle(texts.map { it.text })
            val rows = LabRowExtractor.mergeReadings(words, angle, handwritten)
            val byOcr = LabRowExtractor.extractMerged(rows, specs)
            val regions = specs.filter { it.handwritten }.map { it.key }.distinct()
                .mapNotNull { key -> HandwritingRegion.find(rows, key, specs)?.let { key to it } }.toMap()
            // モデルが動かない端末でも、ふつうの OCR の値は使えるようにする
            val handwriting = runCatching { regions.mapValues { (_, region) -> HandwrittenNumberReader.read(context, bitmap, region) } }
                .onFailure { Log.w(TAG, "handwriting failed", it) }.getOrDefault(emptyMap())
            val byRules = byOcr + handwriting.mapNotNull { (key, readings) ->
                val region = regions.getValue(key)
                val vote = HandwrittenVote.decide(readings, specs.first { it.key == key })
                HandwrittenVote.combine(byOcr[key], vote, region, LabRowExtractor.normalize(region.row.best(specs).text))?.let { key to it }
            }
            Log.d(TAG, "ocr ${SystemClock.elapsedRealtime() - start}ms, ${rows.size} rows")

            val allRows = rows.map { it.best(specs) }
            val slopes = rows.associate { it.box to it.slope }
            val chosenRows = byRules.values.mapNotNull { v -> allRows.firstOrNull { it.box == v.box } }
            val stripRows = StripVerification.candidateRows(allRows, chosenRows, specs)
            val page = allRows.map { it.box }.reduceOrNull(Box::union)
            val textHeight = medianHeight(words.flatten())
            val regionOf = regions.values.associateBy { it.row.box }
            fun strip(scale: Float) = buildStrip(bitmap, stripRows, page, textHeight, scale, handwritten, regionOf) { slopes[it.box] ?: 0f }
            val (strip, rects) = strip(1f)
            // 拡大して見る画像。GPU で描ける大きさ（4096）を超えないようにする
            val largeScale = strip?.let { minOf(2f, 4096f / maxOf(it.width, it.height)) } ?: 1f
            val stripLarge = if (largeScale > 1.1f) strip(largeScale).first else null

            LabScanResult(
                venous = specs.any { it.key == "PO2" } && LabRowExtractor.isVenous(rows),
                found = byRules.mapValues { (_, v) -> v.copy(box = stripRectOf(stripRows, rects, v.box) ?: v.box) },
                strip = strip,
                stripLarge = stripLarge,
                stripRows = stripRows,
                stripRects = rects,
                medGemmaAvailable = strip != null && MedGemmaLabReader.findModel(context) != null,
                handwritingReadings = handwriting,
                ocrReadings = texts.zip(words) { t, w -> t.name to LabRowExtractor.groupRows(w, angle) }.toMap(),
            )
        }

    /** 2 段目: ストリップ画像を MedGemma に読ませ、ルールの値を確かめる。ルールで見つからなかった項目は補う。 */
    suspend fun verify(context: Context, first: LabScanResult, specs: List<LabItemSpec>): LabScanResult {
        val strip = first.strip ?: return first
        if (!first.medGemmaAvailable) return first

        val start = SystemClock.elapsedRealtime()
        val output = MedGemmaLabReader.readBitmap(
            context, strip, StripVerification.prompt(first.stripRows.size, specs),
            StripVerification.maxOutputTokens(specs), StripVerification.answerPattern(specs),
        )
        Log.d(TAG, "medgemma ${SystemClock.elapsedRealtime() - start}ms")
        val byMedGemma = StripVerification.interpret(output, first.stripRows, specs)

        val checks = mutableMapOf<String, Check>()
        val filled = mutableMapOf<String, FoundValue>()
        for (key in specs.map { it.key }.distinct()) {
            val rule = first.found[key]
            val mg = byMedGemma[key]
            val spec = specs.first { it.key == key }
            when {
                // MedGemma だけが読んだ値は、その行の OCR の結果に同じ数値があるときだけ使う
                // （実機で、関係ない行から「43」を作って答えたことがある）
                rule == null && mg != null && StripVerification.canFill(mg, specs.filter { it.key == key }) ->
                    filled[key] = mg.copy(box = stripRectOf(first.stripRows, first.stripRects, mg.box) ?: mg.box)
                // 手書きの数字は OCR が読めないことが多い。MedGemma の値を、確認を促して使う
                rule == null && mg != null && StripVerification.canSuggest(mg, specs.filter { it.key == key }) ->
                    filled[key] = mg.copy(box = stripRectOf(first.stripRows, first.stripRects, mg.box) ?: mg.box, uncertain = true)
                rule == null -> Unit
                mg == null -> checks[key] = Check.NotFound
                // 行の番号は MedGemma がよく取り違える（実機で pO2 と pCO2）ので、値で照らし合わせる
                same(rule.value, mg.value) -> checks[key] = Check.Confirmed
                // OCR が小数点や「-」を落とした（「73」と「7.3」）。MedGemma は画像で読めたので、そちらを使う
                LabRowExtractor.lostMark(weak = rule.printed, strong = mg.printed, signed = spec.signed) ->
                    filled[key] = mg.copy(box = rule.box, upperLimit = rule.upperLimit)
                // 別の項目の値を答えたときは取り違えなので、警告は出さず ✓ も付けない
                first.found.any { (other, v) -> other != key && same(v.value, mg.value) } -> checks[key] = Check.NotFound
                // 手書きは OCR の読み違いが多い。OCR の読みがそろわなかった値は、確認を促したまま MedGemma の値にする
                // （実物: 165.8 を 194、59.3 を 57.3 と読んだ）。印刷の値は MedGemma も誤ることがあるので替えない
                spec.handwritten && rule.uncertain -> {
                    filled[key] = mg.copy(box = rule.box, uncertain = true)
                    checks[key] = Check.Replaced(rule.value)
                }
                else -> checks[key] = Check.Different(mg.value)
            }
        }
        return first.copy(found = first.found + filled.mapValues { it.value.copy(venous = first.venous) }, checks = checks, fromMedGemma = filled.keys)
    }

    private fun same(a: Double, b: Double) = abs(a - b) <= 1e-6 * maxOf(1.0, abs(a))

    // --- ストリップ画像 ---

    /** 元の写真での行の位置 → ストリップ画像での位置 */
    private fun stripRectOf(stripRows: List<OcrRow>, rects: List<Box>, rowBox: Box): Box? =
        stripRows.indexOfFirst { it.box == rowBox }.takeIf { it >= 0 }?.let { rects[it] }

    /** 行を写真から傾きに沿って切り出し、高さをそろえて縦に並べる。左に #番号 を書く。 */
    private fun buildStrip(
        photo: Bitmap, rows: List<OcrRow>, page: Box?, textHeight: Float,
        /** 画像の大きさの倍率。返す位置は倍率 1 のときのもの */ scale: Float,
        /** 手書きの大きな字が切れないように、行の語がすべて入る高さで切り出す */ wholeWords: Boolean,
        /** 手書きの値の場所（行の位置から引く） */ regionOf: Map<Box, HandwritingRegion>, slopeOf: (OcrRow) -> Float,
    ): Pair<Bitmap?, List<Box>> {
        if (rows.isEmpty() || page == null) return null to emptyList()
        // 横は用紙の文字のある範囲いっぱいに切り出す。OCR が項目名を落とした行（「88.0 mmHg」だけ）でも、
        // 画像には項目名が写るので MedGemma が読める
        val left = (page.left - textHeight * 0.35f).coerceAtLeast(0f)
        val right = (page.right + textHeight * 0.35f).coerceAtMost(photo.width.toFloat())
        // 切り出す範囲は、行の語の左右の中央を通る傾いた帯。高さは文字の高さに余白を足したもの
        class Band(val slope: Float, val centerX: Float, val centerY: Float, val height: Float) {
            fun yAt(x: Float) = centerY + slope * (x - centerX)
            fun width() = right - left
            fun height() = height
        }
        val crops = rows.map { row ->
            val slope = slopeOf(row)
            val ys = row.words.map { it.box.centerY - slope * (it.box.centerX - row.box.centerX) }.sorted()
            if (wholeWords) {
                fun offset(w: OcrWord) = slope * (w.box.centerX - row.box.centerX)
                val region = regionOf[row.box]
                val regionY = region?.let { it.centerY + slope * (row.box.centerX - it.centerX) } ?: 0f
                val top = minOf(row.words.minOf { it.box.top - offset(it) }, region?.let { regionY + it.top } ?: Float.MAX_VALUE)
                val bottom = maxOf(row.words.maxOf { it.box.bottom - offset(it) }, region?.let { regionY + it.bottom * 0.7f } ?: 0f)
                Band(slope, row.box.centerX, (top + bottom) / 2, maxOf(textHeight * 1.7f, (bottom - top) * 1.25f))
            } else {
                Band(slope, row.box.centerX, ys[ys.size / 2], textHeight * 1.7f)
            }
        }
        val widths = crops.map { (it.width() * STRIP_ROW_HEIGHT / it.height()).toInt().coerceAtLeast(1) }
        val width = STRIP_NUMBER_WIDTH + widths.max()
        val height = rows.size * (STRIP_ROW_HEIGHT + STRIP_GAP)
        val strip = Bitmap.createBitmap((width * scale).roundToInt(), (height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        canvas.scale(scale, scale)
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
            val half = crop.height / 2
            val matrix = Matrix().apply {
                setPolyToPoly(
                    floatArrayOf(left, crop.yAt(left) - half, right, crop.yAt(right) - half, left, crop.yAt(left) + half), 0,
                    floatArrayOf(dest.left, dest.top, dest.right, dest.top, dest.left, dest.bottom), 0, 3
                )
            }
            canvas.save()
            canvas.clipRect(dest)
            canvas.drawBitmap(photo, matrix, bitmapPaint)
            canvas.restore()
            canvas.drawLine(0f, dest.bottom + STRIP_GAP / 2f, width.toFloat(), dest.bottom + STRIP_GAP / 2f, linePaint)
            Box(dest.left, dest.top, dest.right, dest.bottom)
        }
        return strip to rects
    }

    // --- OCR ---

    private class Reading(val name: String, val text: Text, /** 元の写真の大きさに戻す倍率 */ val scale: Float)

    /** OCR にかける画像: 原寸と、（大きな写真なら）縮小したもの・ぼかしたもの */
    private fun variants(photo: Bitmap): List<Pair<String, Bitmap>> {
        val longSide = maxOf(photo.width, photo.height)
        // もともと小さい画像は、縮小すると小さな字が読めなくなる
        if (longSide < VARIANT_MIN_SIDE) return listOf("full" to photo)
        fun scaled(source: Bitmap, scale: Float) =
            Bitmap.createScaledBitmap(source, (photo.width * scale).toInt(), (photo.height * scale).toInt(), true)
        val small = SMALL_SIDE.toFloat() / longSide
        return listOf(
            "full" to photo,
            // 一度に半分より小さくすると画素が飛ばされて縞が残るので、2 段階で縮小する
            "small" to scaled(scaled(photo, small * 2), small),
            "blur" to scaled(scaled(photo, 0.5f), 1f),
        )
    }

    private fun medianHeight(words: List<OcrWord>): Float =
        if (words.isEmpty()) 1f else words.map { it.box.height }.sorted()[words.size / 2].coerceAtLeast(1f)

    private suspend fun recognize(recognizer: TextRecognizer, bitmap: Bitmap): Text = suspendCancellableCoroutine { cont ->
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** 語とその位置。[scale] を掛けて元の写真の座標にする */
    private fun words(text: Text, scale: Float): List<OcrWord> =
        text.textBlocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { e ->
            e.boundingBox?.let { r -> OcrWord(e.text, Box(r.left * scale, r.top * scale, r.right * scale, r.bottom * scale)) }
        }

    /** 写真の傾き。ML Kit が返す行の角度の中央値。 */
    private fun medianAngle(texts: List<Text>): Float {
        val angles = texts.flatMap { it.textBlocks }.flatMap { it.lines }.map { it.angle }.sorted()
        return if (angles.isEmpty()) 0f else angles[angles.size / 2]
    }
}
