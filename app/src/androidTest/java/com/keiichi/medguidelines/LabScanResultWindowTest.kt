package com.keiichi.medguidelines

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.keiichi.medguidelines.ai.LabReportReader
import com.keiichi.medguidelines.ai.LabScanResult
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.ui.component.LabScanItem
import com.keiichi.medguidelines.ui.component.ScanResultView
import com.keiichi.compose.MedGuidelinesTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** 切り出した画像の浮かぶウィンドウ: ピンチで拡大、帯で移動、閉じて開き直す、下の画面も操作できる */
@RunWith(AndroidJUnit4::class)
class LabScanResultWindowTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun string(id: Int) = context.getString(id)

    private fun fictionalResult(): LabScanResult = runBlocking {
        val file = File(context.cacheDir, "fictional.png")
        InstrumentationRegistry.getInstrumentation().context.assets.open("fictional_lab_report.png").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        LabReportReader.read(context, Uri.fromFile(file), LabItemSpecs.CHILD_PUGH)
    }

    @Test
    fun zoomMoveCloseAndReopen() {
        val result = fictionalResult()
        val items = listOf("TBIL" to "T-Bil", "ALB" to "Alb", "INR" to "PT-INR", "PTP" to "PT").map { (k, n) -> LabScanItem(k, n, "") }
        var clicks = 0
        compose.setContent {
            MedGuidelinesTheme {
                Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) {
                    ScanResultView(result, items, checking = false)
                    Button(onClick = { clicks++ }) { Text("below") }
                }
            }
        }

        // ウィンドウを開いたまま、下の画面のボタンを押せる
        compose.onNodeWithText("below").performClick()
        assertEquals(1, clicks)

        compose.onNodeWithTag("zoomArea").performTouchInput {
            pinch(center - Offset(40f, 0f), center - Offset(160f, 0f), center + Offset(40f, 0f), center + Offset(160f, 0f))
        }
        compose.waitForIdle()
        assertTrue("pinch: ${scale()}", scale() > 1.5f)

        compose.onNodeWithTag("zoomArea").performTouchInput { doubleClick(center) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(1f, scale(), 0.01f)

        compose.onNodeWithContentDescription(string(R.string.labScanCloseImage)).performClick()
        compose.onNodeWithTag("zoomArea").assertDoesNotExist()
        compose.onNodeWithText(string(R.string.labScanOpenImage)).performClick()
        compose.onNodeWithTag("zoomArea").assertExists()

        // 本物のタッチで帯を上へ動かす
        val device = InstrumentationRegistry.getInstrumentation().uiAutomation
        val title = compose.onNodeWithText(string(R.string.labScanImageTitle), useUnmergedTree = true).fetchSemanticsNode()
        val start = title.positionOnScreen + Offset(20f, 10f)
        device.executeShellCommand("input swipe ${start.x.toInt()} ${start.y.toInt()} ${start.x.toInt()} ${start.y.toInt() - 600} 600").close()
        Thread.sleep(2500)
        compose.waitForIdle()
        val moved = compose.onNodeWithText(string(R.string.labScanImageTitle), useUnmergedTree = true).fetchSemanticsNode().positionOnScreen
        assertEquals(start.y - 10f - 600f, moved.y, 30f)
    }

    private fun scale() = compose.onNodeWithTag("zoomArea").fetchSemanticsNode()
        .config[com.keiichi.medguidelines.ui.component.ZoomKey]
}
