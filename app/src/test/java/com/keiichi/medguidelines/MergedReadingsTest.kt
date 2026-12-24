package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.FoundValue
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.LabRowExtractor
import com.keiichi.medguidelines.data.OcrRow
import com.keiichi.medguidelines.data.OcrWord
import com.keiichi.medguidelines.data.StripVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 画面を撮った写真を何通りかに読み、合わせて値を決める。読み違いの形は実際の写真のもの、数値は架空。 */
class MergedReadingsTest {

    /** 1 行を「項目名|値|単位と範囲」で書く。空の列は、その読みで抜けた語。[slope] は行ごとの傾き */
    private fun reading(vararg lines: String, slope: (Int) -> Float = { 0f }): List<OcrWord> =
        lines.flatMapIndexed { i, line ->
            line.split("|").flatMapIndexed { column, cell ->
                cell.split(" ").filter { it.isNotEmpty() }.mapIndexed { k, word ->
                    val x = column * 800f + k * 160f
                    val y = 100f + i * 90f + slope(i) * (x - 800f)
                    OcrWord(word, Box(x, y, x + 140f, y + 50f))
                }
            }
        }

    private fun read(vararg readings: List<OcrWord>): Map<String, FoundValue> =
        LabRowExtractor.extractMerged(LabRowExtractor.mergeReadings(readings.toList()), LabItemSpecs.ACUTE_PANCREATITIS)

    @Test
    fun lostDecimalPointIsOutvotedEvenWhenMoreCommon() {
        val found = read(reading("UN|73|mg'dL820"), reading("UN|73|mg/dL"), reading("UN|7.3|mg/dL 8-20"))
        assertEquals(7.3, found["BUN"]!!.value, 1e-9)
        assertEquals(20.0, found["BUN"]!!.upperLimit!!, 1e-9)
    }

    @Test
    fun trailingZeroAfterLostDecimalPoint() {
        assertEquals(18.0, read(reading("UN|180|mgdL"), reading("UN|18.0|mg dL"))["BUN"]!!.value, 1e-9)
    }

    @Test
    fun lostMinusSign() {
        assertEquals(-4.1, read(reading("BE(B)|4.1|mmol/L"), reading("BE(B)|-4.1|mmol/L"))["BE"]!!.value, 1e-9)
        assertEquals(-4.1, read(reading("BE(B)|一4.1|mmol/ L"))["BE"]!!.value, 1e-9)
    }

    @Test
    fun decimalSplitBySpaceIsNotReadAsZero() {
        assertNull(read(reading("CRP|0 07|mg dL 0-0.14"))["CRP"])
        assertEquals(0.07, read(reading("CRP|0 07|mg dL"), reading("CRP|0.07|mg/dL"))["CRP"]!!.value, 1e-9)
    }

    @Test
    fun gapAndGluedReadingsTogetherRevealDecimalPoint() {
        assertEquals(1.28, read(reading("CRP|128mg/dL|H 0-0.14"), reading("CRP|1 28|mg/dL"))["CRP"]!!.value, 1e-9)
        // BUN 128 はありうるので、1.28 にはしない
        assertEquals(128.0, read(reading("UN|128|mg/dL 8-20"), reading("UN|1 28|mg/dL"))["BUN"]!!.value, 1e-9)
    }

    @Test
    fun plateletCountGluedToItsUnit() {
        for (text in listOf("24310\"3/uL", "243|10^3/uL", "24310^3/uL", "243 10\"3/uL158348")) {
            val row = OcrRow(listOf(OcrWord("血小板 $text", Box(0f, 0f, 900f, 30f))))
            assertEquals(text, 24.3, LabRowExtractor.extract(listOf(row), LabItemSpecs.ACUTE_PANCREATITIS)["PLT"]!!.value, 1e-9)
        }
    }

    @Test
    fun garbledEgfrUnitIsNotBaseExcess() {
        assertNull(read(reading("好中球|51.6|% 39.7~70.6 eGFR 33.1 et Be 2"))["BE"])
        // BE は必ず小数で印刷される。「3.8」の小数点が落ちた「38」かもしれない
        assertNull(read(reading("BE(B)|-38|mmol/L"))["BE"])
        assertEquals(-2.0, read(reading("BE(B)|-20|mmol/L"), reading("BE(B)|-2.0|mmol/L"))["BE"]!!.value, 1e-9)
    }

    @Test
    fun urineLabelInSecondColumnSeenByOneReadingOnly() {
        // 英語の OCR が「随時尿CRE」の「尿」を落とした
        val found = read(
            reading("PDW|9.1|fL 9.6~15.2 随時尿CRE 21.04 mg/dL", "クレアチニン|0.92|mg/dL 0.65-1.07"),
            reading("PDW|9.1|fL 9.6~15.2 CRE 21.04 mg/dL", "|0.92|mg/dL 0.65-1.07"),
        )
        assertEquals(0.92, found["CRE"]!!.value, 1e-9)
    }

    @Test
    fun blankResultDoesNotTakeValueFromSecondColumn() {
        assertNull(read(reading("CRP||mg/dL eGFR 33.1"))["CRP"])
        assertNull(read(reading("CRP||FIB-4index 3.21"))["CRP"])
        assertEquals(18.2, read(reading("UN 尿素窒素|18.2|mg/dL 8-20 溶血 0"))["BUN"]!!.value, 1e-9)
    }

    @Test
    fun evenSplitIsNotRead() {
        assertNull(read(reading("LD|310|U/L"), reading("LD|370|U/L"))["LDH"])
    }

    @Test
    fun labelFromOneReadingAndValueFromAnother() {
        // 日本語の OCR は値を、英語の OCR は項目名を落とした
        val found = read(reading("クレアチーン||0.65-1.07"), reading("|0.88|mg/dL 0.65-1.07"))
        assertEquals(0.88, found["CRE"]!!.value, 1e-9)
    }

    @Test
    fun droppedCInPco2IsNotPo2() {
        val found = read(
            reading("Po.|42.5|", "|171.0|"),
            reading("pCO,|42.5|mmHg", "pO,|171.0|mmHg"),
        )
        assertEquals(171.0, found["PO2"]!!.value, 1e-9)
    }

    @Test
    fun venousPo2IsFlaggedAndIonizedCalciumIsNotUsed() {
        val found = read(
            reading("ジョウミャクケサンプル", "pCO,|51.0|mmHg", "pO2|22.0|mmHg", "BE(B)|-1.1|mmol/L", "Ca*|4.7|mg/dL", "Ca**(7.4)|4.6|mg/dL")
        )
        assertEquals(setOf("BE", "PO2"), found.keys)
        assertEquals(22.0, found["PO2"]!!.value, 1e-9)
        assertTrue(found["PO2"]!!.venous)
        val arterial = read(reading("ドウミャクケツサンプル", "pCO,|41.0|mmHg", "pO2|92.0|mmHg", "Ca|4.7|mg/dL"))
        assertEquals(setOf("PO2"), arterial.keys)
        assertFalse(arterial["PO2"]!!.venous)
    }

    @Test
    fun rowsTiltedDifferentlyAtTopAndBottom() {
        // 斜めから撮った画面: 上の行は右上がり、下の行は右下がり。行の間隔は 90、傾きのずれは最大で約 60
        val lines = Array(24) { i -> if (i == 0) "LD|310|U/L" else if (i == 23) "CRP|0.05|mg/dL" else "X$i|${i}.5|g/L" }
        val words = reading(*lines, slope = { i -> (i - 11.5f) / 11.5f * 0.04f })
        val found = read(words)
        assertEquals(310.0, found["LDH"]!!.value, 1e-9)
        assertEquals(0.05, found["CRP"]!!.value, 1e-9)
        assertEquals(24, LabRowExtractor.mergeReadings(listOf(words)).size)
    }

    @Test
    fun medGemmaDoesNotFillFromUrineRow() {
        fun value(label: String) = FoundValue(5.2, 5.2, "mg/g", label, Box(0f, 0f, 1f, 1f))
        val cre = LabItemSpecs.ACUTE_PANCREATITIS.filter { it.key == "CRE" }
        assertFalse(StripVerification.canFill(value("尿ALBクレアチニン算値 5.2 mg'g"), cre))
        assertTrue(StripVerification.canFill(value("クレアチニン 5.2 mg dL"), cre))
        assertTrue(StripVerification.canFill(value("5.2 mg/dL"), cre))
    }
}
