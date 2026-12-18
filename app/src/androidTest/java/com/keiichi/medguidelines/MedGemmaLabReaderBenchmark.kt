package com.keiichi.medguidelines

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.keiichi.medguidelines.ai.LabReportReader
import com.keiichi.medguidelines.ai.MedGemmaLabReader
import com.keiichi.medguidelines.data.LabItemSpec
import com.keiichi.medguidelines.data.LabItemSpecs
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 実機で、検査結果の写真の読み取り（OCR とルール → 切り出した行を MedGemma で確認）の時間と正確さを測る。
 * 架空の検査結果の画像を使う。MedGemma が端末に無ければ、ルールだけの結果になる。
 *
 * connectedAndroidTest はアプリをアンインストールしてモデルも消すので、APK を入れてから am instrument で動かす:
 *   adb install -r app-debug.apk && adb install -r app-debug-androidTest.apk
 *   adb shell am instrument -w -e class com.keiichi.medguidelines.MedGemmaLabReaderBenchmark \
 *     com.keiichi.medguidelines.test/androidx.test.runner.AndroidJUnitRunner
 *   adb logcat -s MedGemmaBenchmark
 */
@RunWith(AndroidJUnit4::class)
class MedGemmaLabReaderBenchmark {

    /** 正解: T-Bil 2.6 / Alb 3.1 / INR 1.42 / PT% 58（英語版は T-Bil 2.1 / Alb 2.7 / INR 1.85 / PT% なし） */
    @Test
    fun childPugh() = measure(
        LabItemSpecs.CHILD_PUGH, listOf("fictional_lab_report.png", "fictional_lab_report_en.png")
    )

    /**
     * 正解（英語）: pH 7.312 / PCO2 52.4 / PO2 68.0 / HCO3 25.9 / Na 138 / K 4.3 / Cl 101 / Alb なし
     * 正解（日本語）: pH 7.452 / PCO2 32.1 / PO2 82.5 / HCO3 22.0 / Na 135 / K 3.6 / Cl 98 / Alb 3.4
     */
    @Test
    fun bloodGas() = measure(
        LabItemSpecs.BLOOD_GAS, listOf("fictional_blood_gas_en.png", "fictional_blood_gas_ja.png")
    )

    private fun measure(specs: List<LabItemSpec>, assets: List<String>) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        MedGemmaLabReader.prewarm(context)
        for (asset in assets) {
            val image = File(context.cacheDir, asset)
            InstrumentationRegistry.getInstrumentation().context.assets
                .open(asset).use { input -> image.outputStream().use { input.copyTo(it) } }
            val start = System.nanoTime()
            val first = LabReportReader.read(context, Uri.fromFile(image), specs)
            val rulesSeconds = (System.nanoTime() - start) / 1e9
            val checked = LabReportReader.verify(context, first, specs)
            val totalSeconds = (System.nanoTime() - start) / 1e9
            first.strip?.let { strip ->
                File(context.cacheDir, "strip_$asset").outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            Log.i(
                TAG,
                "asset=$asset rules=%.1fs total=%.1fs strip=${first.stripRows.size} rows ".format(rulesSeconds, totalSeconds) +
                    "values=${checked.values} checks=${checked.checks} fromMedGemma=${checked.fromMedGemma}"
            )
        }
    }

    private companion object {
        const val TAG = "MedGemmaBenchmark"
    }
}
