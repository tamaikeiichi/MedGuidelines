package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.LabRowExtractor
import com.keiichi.medguidelines.data.OcrRow
import com.keiichi.medguidelines.data.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LabRowExtractorTest {

    /** 1 行 = 1 文字列。語は空白で区切り、左から順に並べる。 */
    private fun rows(vararg lines: String): List<OcrRow> = lines.mapIndexed { y, line ->
        OcrRow(line.split(" ").filter { it.isNotEmpty() }.mapIndexed { x, word ->
            OcrWord(word, Box(x * 100f, y * 40f, x * 100f + 90f, y * 40f + 30f))
        })
    }

    @Test
    fun readsFictionalReport() {
        val found = LabRowExtractor.extract(
            specs = LabItemSpecs.CHILD_PUGH,
            rows = rows(
                "項目 結果 単位 基準値",
                "AST 68 U/L 13-30",
                "T-Bil 総ビリルビン 2.6 mg/dL 0.4-1.5",
                "D-Bil 直接ビリルビン 1.4 mg/dL 0.0-0.4",
                "TP 総蛋白 6.4 g/dL 6.6-8.1",
                "Alb アルブミン 3.1 g/dL 4.1-5.1",
                "A/G比 0.94 1.32-2.23",
                "PT活性 58 % 70-130",
                "PT-INR 1.42 0.85-1.15",
            )
        )
        assertEquals(2.6, found["TBIL"]!!.value, 1e-9)
        assertEquals("mg/dL", found["TBIL"]!!.unit)
        assertEquals("T-Bil 総ビリルビン", found["TBIL"]!!.label)
        assertEquals(3.1, found["ALB"]!!.value, 1e-9)
        assertEquals(1.42, found["INR"]!!.value, 1e-9)
        assertEquals(58.0, found["PTP"]!!.value, 1e-9)
    }

    @Test
    fun readsEnglishReport() {
        val found = LabRowExtractor.extract(
            specs = LabItemSpecs.CHILD_PUGH,
            rows = rows(
                "Bilirubin, Direct 0.2 mg/dL 0.0-0.3",
                "Bilirubin, Total 0.6 mg/dL 0.1-1.2",
                "Albumin/Globulin Ratio 1.5",
                "Albumin 4.1 g/dL 3.5-5.0",
                "Prothrombin Time 11.8 sec",
                "Prothrombin Activity 102 %",
                "INR 0.99",
            )
        )
        assertEquals(0.6, found["TBIL"]!!.value, 1e-9)
        assertEquals(4.1, found["ALB"]!!.value, 1e-9)
        assertEquals(102.0, found["PTP"]!!.value, 1e-9)
        assertEquals(0.99, found["INR"]!!.value, 1e-9)
    }

    @Test
    fun englishTotalBilirubinWording() {
        assertEquals(1.1, LabRowExtractor.extract(rows("Total Bilirubin 1.1 mg/dL"), LabItemSpecs.CHILD_PUGH)["TBIL"]!!.value, 1e-9)
        assertNull(LabRowExtractor.extract(rows("Indirect Bilirubin 0.9 mg/dL"), LabItemSpecs.CHILD_PUGH)["TBIL"])
    }

    @Test
    fun joinsDecimalSplitByOcr() {
        // 実物の写真で ML Kit が「0.60」を「0.」「60」の 2 語に分けた
        val found = LabRowExtractor.extract(rows("T-Bil 0. 60 mg/dL 0.40 - 1.50", "D-Bil 0. 20 mg/dL"), LabItemSpecs.CHILD_PUGH)
        assertEquals(0.6, found["TBIL"]!!.value, 1e-9)
    }

    @Test
    fun directBilirubinBeforeTotalIsSkipped() {
        val found = LabRowExtractor.extract(rows("D-Bil 0.2 mg/dL", "T-Bil 0.6 mg/dL"), LabItemSpecs.CHILD_PUGH)
        assertEquals(0.6, found["TBIL"]!!.value, 1e-9)
    }

    @Test
    fun albuminGlobulinRatioIsNotAlbumin() {
        val found = LabRowExtractor.extract(rows("アルブミン/グロブリン比 1.2", "ALB 4.1 g/dL"), LabItemSpecs.CHILD_PUGH)
        assertEquals(4.1, found["ALB"]!!.value, 1e-9)
    }

    @Test
    fun skipsReferenceRangeWhenValueIsAfterIt() {
        // 基準値が結果より左にある様式
        val found = LabRowExtractor.extract(rows("T-BIL 0.4-1.5 0.8 H"), LabItemSpecs.CHILD_PUGH)
        assertEquals(0.8, found["TBIL"]!!.value, 1e-9)
    }

    @Test
    fun fullWidthCharactersAndFlags() {
        val found = LabRowExtractor.extract(rows("総ビリルビン ２．６ H ｍｇ／ｄＬ", "ＰＴ活性 ５８ L ％"), LabItemSpecs.CHILD_PUGH)
        assertEquals(2.6, found["TBIL"]!!.value, 1e-9)
        assertEquals(58.0, found["PTP"]!!.value, 1e-9)
    }

    @Test
    fun plainPtRowWithPercentUnit() {
        val found = LabRowExtractor.extract(rows("PT 12.1 秒", "PT 72 %", "PT-INR 1.10"), LabItemSpecs.CHILD_PUGH)
        assertEquals(72.0, found["PTP"]!!.value, 1e-9)
        assertEquals(1.10, found["INR"]!!.value, 1e-9)
    }

    @Test
    fun twoColumnLayoutInOneRow() {
        val found = LabRowExtractor.extract(rows("T-Bil 0.6 mg/dL 0.4-1.5 PT-INR 0.99 0.85-1.15"), LabItemSpecs.CHILD_PUGH)
        assertEquals(0.6, found["TBIL"]!!.value, 1e-9)
        assertEquals(0.99, found["INR"]!!.value, 1e-9)
    }

    @Test
    fun implausibleValueIsRejected() {
        // 単位の列を数値と取り違えたような値は採らない
        assertNull(LabRowExtractor.extract(rows("Alb 410 g/dL"), LabItemSpecs.CHILD_PUGH)["ALB"])
    }

    @Test
    fun siUnitsAreAccepted() {
        val found = LabRowExtractor.extract(rows("T-Bil 34.2 µmol/L", "Alb 31 g/L"), LabItemSpecs.CHILD_PUGH)
        assertEquals(2.0, found["TBIL"]!!.value, 1e-9)
        assertEquals(34.2, found["TBIL"]!!.printed, 1e-9)
        assertEquals(3.1, found["ALB"]!!.value, 1e-9)
    }

    @Test
    fun groupsWordsIntoRowsAndCorrectsTilt() {
        // 右に行くほど 5% 下がる（約 3 度）傾いた写真
        fun word(text: String, x: Float, y: Float) =
            OcrWord(text, Box(x, y + x * 0.05f, x + 80f, y + x * 0.05f + 30f))
        val words = listOf(
            word("T-Bil", 0f, 100f), word("2.6", 400f, 100f), word("mg/dL", 600f, 100f),
            word("D-Bil", 0f, 140f), word("1.4", 400f, 140f), word("mg/dL", 600f, 140f),
        )
        val rows = LabRowExtractor.groupRows(words, angleDegrees = 2.86f)
        assertEquals(listOf("T-Bil 2.6 mg/dL", "D-Bil 1.4 mg/dL"), rows.map { it.text })
        // 傾きを直さないと行が崩れる
        assertFalse(LabRowExtractor.groupRows(words).map { it.text }.contains("T-Bil 2.6 mg/dL"))
    }
}
