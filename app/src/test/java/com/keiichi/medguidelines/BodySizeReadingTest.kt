package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.BodySizeSpecs
import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.FoundValue
import com.keiichi.medguidelines.data.HandwritingRegion
import com.keiichi.medguidelines.data.HandwrittenVote
import com.keiichi.medguidelines.data.LabRowExtractor
import com.keiichi.medguidelines.data.OcrRow
import com.keiichi.medguidelines.data.OcrWord
import com.keiichi.medguidelines.data.StripVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 身長・体重の読み取り。数値はすべて架空。 */
class BodySizeReadingTest {

    /** 語を 160 ごとに並べる。「_」はその読みで抜けた語 */
    private fun reading(vararg lines: String): List<OcrWord> = lines.flatMapIndexed { i, line ->
        line.split(" ").mapIndexedNotNull { k, word ->
            if (word == "_") null else OcrWord(word, Box(k * 160f, 100f + i * 120f, k * 160f + 140f, 150f + i * 120f))
        }
    }

    private fun read(vararg readings: List<OcrWord>): Map<String, FoundValue> =
        LabRowExtractor.extractMerged(LabRowExtractor.mergeReadings(readings.toList(), 0f, handwritten = true), BodySizeSpecs.ALL)

    private fun check(height: Double?, weight: Double?, vararg lines: String) {
        val found = read(reading(*lines))
        val name = lines.joinToString(" / ")
        assertEquals("height: $name", height, found["HEIGHT"]?.value?.let { Math.round(it * 100) / 100.0 })
        assertEquals("weight: $name", weight, found["WEIGHT"]?.value?.let { Math.round(it * 100) / 100.0 })
    }

    @Test
    fun printedForms() {
        check(165.2, 60.3, "身長 165.2 cm", "体重 60.3 kg", "BMI 22.1")
        check(165.2, 60.3, "身長 165.2 ㎝ 体重 60.3 ㎏ BMI 22.1 kg/m2")
        check(165.0, 60.0, "身長165cm体重60kg")
        check(158.0, 48.5, "Height: 158 cm", "Weight: 48.5 kg")
        check(158.0, 48.5, "BH 158 BW 48.5")
        check(158.0, 48.5, "BH158 BW48.5")
        check(165.0, null, "身長 1.65 m")
        check(null, 68.04, "Weight 150 lbs")
    }

    @Test
    fun heightAndWeightTogether() {
        check(165.0, 60.0, "身長/体重 165/60")
        check(165.0, 60.0, "身長・体重 165 cm ・ 60 kg")
    }

    @Test
    fun notesWithoutLabels() {
        check(165.0, 60.0, "165cm 60kg")
        check(165.0, 60.0, "72歳 男性 165 cm / 60 kg")
        check(165.0, 60.0, "165 cm", "60 kg")
        check(null, null, "握力 35 kg")
        check(null, null, "腹囲 102 cm")
        check(null, null, "投与量 5 mg/kg", "処方 28 日分")
    }

    @Test
    fun valuesUnderHeaders() {
        check(165.2, 60.3, "身長 体重 BMI", "165.2 60.3 22.1")
        check(165.2, 60.3, "身長(cm) 体重(kg) BMI", "165.2 60.3 22.1")
        check(null, null, "身長・体重測定", "72 歳")
    }

    @Test
    fun handwrittenDigitsReadAsLetters() {
        check(165.0, 60.0, "身長 l6S cm", "体重 6O kg")
        check(160.0, 56.0, "身長 I60 Cm", "体重 S6 kq")
        check(165.0, 60.5, "身長 1 65 cn", "体重 60,5 k9")
        check(165.0, 60.0, "身長 1 6 5 cm", "体重 6 0 kg")
        check(165.0, 60.0, "身表 165 cm", "休重 60 kg")
    }

    @Test
    fun ambiguousHandwritingIsNotGuessed() {
        // 60.5 か、60 と別の 5 か
        check(null, null, "身長 165 5 cm", "体重 60 5 kg")
        // 枠の線か、160 kg の 1 か
        check(null, null, "体重 l60 kg")
        // もう 1 桁が読めていない
        check(null, null, "身長 1 cm", "体重 6 kg")
        check(null, null, "身長 1", "体重 6")
    }

    @Test
    fun otherItemsAreNotUsed() {
        check(165.0, 60.0, "身長 165 cm", "標準体重 59.9 kg", "体重 60 kg")
        check(165.0, 60.0, "身長 165 cm", "20 歳時の体重 52 kg", "体重 60 kg")
        check(null, null, "体重減少 3.5 kg", "目標体重 55 kg")
        check(null, null, "Ht 42.0 %")
        check(null, null, "Ht 42.0")
        check(165.0, 60.0, "身長 165 cm 体重 60 kg 腹囲 102 cm")
    }

    @Test
    fun blankFieldDoesNotTakeTheNextValue() {
        check(null, 60.0, "身長 cm 体重 60 kg")
        check(null, 60.0, "身長 体重 60")
        check(165.0, null, "体重 kg 身長 165 cm")
        check(165.0, null, "身長 165 cm 体重 BMI 22.0")
        // 英語の OCR が「体重」を読めなくても、身長の空欄に体重を入れない
        val found = read(reading("身長 _ 体重 60"), reading("_ _ #1 60"), reading("_ _ _ 60"))
        assertNull(found["HEIGHT"])
        assertEquals(60.0, found["WEIGHT"]!!.value, 1e-9)
    }

    @Test
    fun readingsMustAgree() {
        val majority = read(reading("身長 165 cm"), reading("身長 165 cm"), reading("身長 105 cm"))["HEIGHT"]!!
        assertEquals(165.0, majority.value, 1e-9)
        assertFalse(majority.uncertain)
        assertNull(read(reading("身長 165 cm"), reading("身長 105 cm"))["HEIGHT"])
        assertNull(read(reading("身長 165 cm"), reading("身長 165 cm"), reading("身長 105 cm"), reading("身長 185 cm"))["HEIGHT"])
        assertTrue(read(reading("身長 165 cm"), reading("身長 _ cm"))["HEIGHT"]!!.uncertain)
        assertEquals(60.5, read(reading("体重 60.5 kg"), reading("体重 605 kg"))["WEIGHT"]!!.value, 1e-9)
    }

    @Test
    fun largeHandwritingOffTheLineBelongsToTheLabel() {
        fun line(top: Float, label: String, value: String) = listOf(
            OcrWord(label, Box(0f, top, 100f, top + 40f)), OcrWord(value, Box(200f, top - 60f, 400f, top + 30f)),
        )
        // 手書きは印刷の 2 倍以上の大きさで、上にずれている
        val words = line(100f, "身長", "165") + line(230f, "体重", "60") +
            (0..5).map { OcrWord("印刷", Box(0f, 400f + it * 70, 100f, 440f + it * 70)) }
        val found = read(words, words)
        assertEquals(165.0, found["HEIGHT"]!!.value, 1e-9)
        assertEquals(60.0, found["WEIGHT"]!!.value, 1e-9)
    }

    @Test
    fun handwritingRegionLiesBetweenLabelAndUnit() {
        // 値は OCR が見つけられなかった
        val words = reading("問診票", "身長 _ _ _ cm", "体重 _ _ _ kg", "標準体重 _ _ _ kg")
        val rows = LabRowExtractor.mergeReadings(listOf(words), 0f, handwritten = true)
        val height = HandwritingRegion.find(rows, "HEIGHT", BodySizeSpecs.ALL)!!
        assertTrue(height.left in 140f..160f && height.right in 620f..640f)
        // 上下の行にかからない
        assertTrue(height.centerY + height.top >= 150f - 1f && height.centerY + height.bottom <= 340f + 1f)
        assertEquals(365f, HandwritingRegion.find(rows, "WEIGHT", BodySizeSpecs.ALL)!!.centerY, 15f)
        val ideal = LabRowExtractor.mergeReadings(listOf(reading("標準体重 _ _ kg")), 0f, handwritten = true)
        assertNull(HandwritingRegion.find(ideal, "WEIGHT", BodySizeSpecs.ALL))
    }

    @Test
    fun handwritingVote() {
        val spec = BodySizeSpecs.ALL.first { it.key == "WEIGHT" }
        fun decide(vararg readings: String) = HandwrittenVote.decide(readings.toList(), spec)
        assertTrue(decide("60.5", "60.5", "60.5.")!!.unanimous)
        assertFalse(decide("60.5", "60.5", "60.5", "6.05")!!.unanimous)
        assertNull(decide("60", "60"))
        assertNull(decide("60", "60", "60", "66", "66", "66"))
        assertNull(decide("6.0.5", "6.0.5", "6.0.5"))
        assertNull(decide())
    }

    @Test
    fun medGemmaMaySuggestOnlyOnALabelledRow() {
        val rows = listOf("身長 cm", "標準体重 kg", "年齢").map { OcrRow(listOf(OcrWord(it, Box(0f, 0f, 1f, 1f)))) }
        fun suggest(key: String, answer: String): Boolean {
            val value = StripVerification.interpret(answer, rows, BodySizeSpecs.ALL)[key]!!
            return StripVerification.canSuggest(value, BodySizeSpecs.ALL.filter { it.key == key })
        }
        assertTrue(suggest("HEIGHT", "HEIGHT | #1 | 165 cm"))
        assertFalse(suggest("WEIGHT", "WEIGHT | #2 | 60 kg"))
        assertFalse(suggest("WEIGHT", "WEIGHT | #3 | 65 kg"))
    }
}
