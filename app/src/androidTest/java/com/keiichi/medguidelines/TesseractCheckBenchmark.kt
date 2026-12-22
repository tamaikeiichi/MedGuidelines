package com.keiichi.medguidelines

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.googlecode.tesseract.android.TessBaseAPI
import com.keiichi.medguidelines.ai.Check
import com.keiichi.medguidelines.ai.LabReportReader
import com.keiichi.medguidelines.ai.LabScanResult
import com.keiichi.medguidelines.data.LabItemSpec
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.LabRowExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** 切り出した行を Tesseract で読み、ルールの値の答え合わせに使えるかを調べる（MedGemma 2 との比較用）。 */
@RunWith(AndroidJUnit4::class)
class TesseractCheckBenchmark {
    private val number = Regex("""(?<![\d.])\d+(?:\.\d+)?(?![\d.])""")

    /** 架空の画像。読んだ文字もログに出す */
    @Test
    fun fictionalReports() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val assets = listOf(
            "fictional_blood_gas_en.png" to LabItemSpecs.BLOOD_GAS, "fictional_blood_gas_ja.png" to LabItemSpecs.BLOOD_GAS,
            "fictional_lab_report.png" to LabItemSpecs.CHILD_PUGH, "fictional_lab_report_en.png" to LabItemSpecs.CHILD_PUGH,
        )
        for ((asset, specs) in assets) {
            val image = File(context.cacheDir, asset)
            instrumentation.context.assets.open(asset).use { i -> image.outputStream().use { i.copyTo(it) } }
            compare(context, asset, Uri.fromFile(image), specs, logText = true)
        }
    }

    /** 端末に残っている実際の撮影。患者の情報なので、値も文字もログに出さず、一致したかだけを出す */
    @Test
    fun capturedPhotos() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val photos = File(context.cacheDir, "photos").listFiles().orEmpty().filter { it.length() > 0 }.sortedBy { it.name }
        photos.forEachIndexed { i, photo ->
            val uri = Uri.fromFile(photo)
            val specs = listOf(LabItemSpecs.BLOOD_GAS, LabItemSpecs.CHILD_PUGH)
                .maxBy { LabReportReader.read(context, uri, it).found.size }
            compare(context, "photo${i + 1}", uri, specs, logText = false)
        }
    }

    private suspend fun compare(context: Context, name: String, uri: Uri, specs: List<LabItemSpec>, logText: Boolean) {
        val first = LabReportReader.read(context, uri, specs)
        val strip = first.strip ?: return Unit.also { Log.i(TAG, "$name no strip") }
        val tess = tesseract(context)
        val kind = if (specs === LabItemSpecs.BLOOD_GAS) "gas" else "childpugh"
        for (prep in Prep.entries) for (mode in listOf(7, 6)) {
            tess.pageSegMode = mode
            val start = System.nanoTime()
            val texts = first.stripRects.map { r -> readRow(tess, strip, r.top.toInt(), r.bottom.toInt(), prep) }
            val ms = (System.nanoTime() - start) / 1_000_000
            Log.i(TAG, "$name $kind $prep psm=$mode ${ms}ms empty=${texts.count { it.isBlank() }}/${texts.size} ${agreement(first, texts)}")
        }
        tess.recycle()
        if (!logText && first.medGemmaAvailable) {
            val start = System.nanoTime()
            val checked = LabReportReader.verify(context, first, specs)
            val ok = checked.checks.values.count { it == Check.Confirmed }
            Log.i(TAG, "$name $kind MEDGEMMA ${(System.nanoTime() - start) / 1_000_000}ms agree=$ok/${first.found.size} " +
                "different=${checked.checks.filterValues { it is Check.Different }.keys} filled=${checked.fromMedGemma}")
        }
    }

    private enum class Prep { RAW, STRETCH, LOCAL_BW }

    /** 項目ごとに、ルールの値と同じ数字が Tesseract の読みにあるか */
    private fun agreement(first: LabScanResult, texts: List<String>): String {
        val ok = first.found.mapValues { (_, v) ->
            val row = first.stripRects.indexOf(v.box)
            row >= 0 && number.findAll(LabRowExtractor.normalize(texts[row])).any { it.value.toDouble() == v.printed }
        }
        return "agree=${ok.count { it.value }}/${ok.size} missed=${ok.filterValues { !it }.keys}"
    }

    private fun readRow(tess: TessBaseAPI, strip: Bitmap, top: Int, bottom: Int, prep: Prep): String {
        val x = LabReportReader.STRIP_NUMBER_WIDTH
        val w = strip.width - x
        val h = minOf(bottom, strip.height) - top
        val px = IntArray(w * h).also { strip.getPixels(it, 0, w, x, top, w, h) }
        val gray = IntArray(w * h) { i -> ((px[i] shr 16 and 255) * 30 + (px[i] shr 8 and 255) * 59 + (px[i] and 255) * 11) / 100 }
        val out = when (prep) {
            Prep.RAW -> gray
            Prep.STRETCH -> {
                val sorted = gray.sortedArray()
                val lo = sorted[sorted.size / 100]
                val hi = maxOf(sorted[sorted.size / 2], lo + 1) // 中央値は紙の明るさ
                IntArray(gray.size) { ((gray[it] - lo) * 255 / (hi - lo)).coerceIn(0, 255) }
            }
            Prep.LOCAL_BW -> {
                // まわりの平均より十分暗い所を字とする
                val sum = Array(h + 1) { LongArray(w + 1) }
                for (y in 0 until h) for (c in 0 until w) sum[y + 1][c + 1] = gray[y * w + c] + sum[y][c + 1] + sum[y + 1][c] - sum[y][c]
                IntArray(gray.size) { i ->
                    val y = i / w; val c = i % w
                    val y0 = maxOf(0, y - 20); val y1 = minOf(h, y + 21); val c0 = maxOf(0, c - 20); val c1 = minOf(w, c + 21)
                    val mean = (sum[y1][c1] - sum[y0][c1] - sum[y1][c0] + sum[y0][c0]) / ((y1 - y0) * (c1 - c0))
                    if (gray[i] < mean * 0.85) 0 else 255
                }
            }
        }
        // 端に字が触れると読めないので余白を付ける
        val pad = 20
        val image = Bitmap.createBitmap(w + 2 * pad, h + 2 * pad, Bitmap.Config.ARGB_8888)
        image.eraseColor(if (prep == Prep.RAW) (0xFF shl 24) or (gray.sortedArray()[gray.size / 2] * 0x010101) else -1)
        image.setPixels(IntArray(out.size) { (0xFF shl 24) or (out[it] * 0x010101) }, 0, w, pad, pad, w, h)
        tess.setImage(image)
        return tess.utF8Text.orEmpty().trim()
    }

    private fun tesseract(context: Context): TessBaseAPI {
        val dir = File(context.cacheDir, "tess/tessdata").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().context.assets.open("tessdata/eng.traineddata")
            .use { i -> File(dir, "eng.traineddata").outputStream().use { i.copyTo(it) } }
        return TessBaseAPI().apply {
            check(init(dir.parent!!, "eng"))
            pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE
        }
    }

    private companion object {
        const val TAG = "TesseractBenchmark"
    }
}
