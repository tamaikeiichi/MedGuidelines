package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.OcrRow
import com.keiichi.medguidelines.data.OcrWord
import com.keiichi.medguidelines.data.StripVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StripVerificationTest {

    private fun row(text: String, y: Int) = OcrRow(listOf(OcrWord(text, Box(0f, y * 40f, 500f, y * 40f + 30f))))

    private val rows = listOf(
        "WBC 5.8", "AST 68 U/L", "T-Bil 総ビリルビン 0. 60 mg/dL", "D-Bil 直接ビリルビン 0.20 mg/dL",
        "TP 6.4 g/dL", "Alb アルブミン 4.1 g/dL", "A/G比 1.2", "PT活性 102 %", "PT-INR 0.99", "APTT 30",
    ).mapIndexed { i, t -> row(t, i) }

    @Test
    fun picksRelatedRowsIncludingConfusingOnes() {
        val picked = StripVerification.candidateRows(rows, chosen = listOf(rows[2]), specs = LabItemSpecs.CHILD_PUGH).map { it.text }
        assertEquals(
            listOf(
                "T-Bil 総ビリルビン 0. 60 mg/dL", "D-Bil 直接ビリルビン 0.20 mg/dL",
                "Alb アルブミン 4.1 g/dL", "PT活性 102 %", "PT-INR 0.99"
            ),
            picked
        )
    }

    @Test
    fun includesRowsWhoseLabelOcrDropped() {
        val rows = listOf("pH 7.402", "88.0 mmHg", "2026.01.15 08:00", "4.05 mmol/L", "Hct 38").mapIndexed { i, t -> row(t, i) }
        val picked = StripVerification.candidateRows(rows, emptyList(), LabItemSpecs.BLOOD_GAS).map { it.text }
        assertEquals(listOf("pH 7.402", "88.0 mmHg", "4.05 mmol/L"), picked)
    }

    @Test
    fun keepsChosenRowsWhenTooMany() {
        val many = (0 until 20).map { row("Bil row $it 1.0", it) }
        val picked = StripVerification.candidateRows(many, chosen = listOf(many[19]), specs = LabItemSpecs.CHILD_PUGH, max = 5)
        assertEquals(5, picked.size)
        assertEquals(many[19], picked.last())
    }

    @Test
    fun mapsStripNumbersBackToRows() {
        val strip = StripVerification.candidateRows(rows, chosen = emptyList(), specs = LabItemSpecs.CHILD_PUGH)
        val found = StripVerification.interpret(
            "TBIL | #1 | 0.60 mg/dL\nALB | #3 | 4.1 g/dL\nINR | #5 | 0.99\nPTP | #4 | 102 %",
            strip,
            LabItemSpecs.CHILD_PUGH,
        )
        assertEquals(0.6, found["TBIL"]!!.value, 1e-9)
        assertEquals(strip[0].box, found["TBIL"]!!.box)
        assertEquals(4.1, found["ALB"]!!.value, 1e-9)
        assertEquals(102.0, found["PTP"]!!.value, 1e-9)
    }

    @Test
    fun promptListsEachKeyOnce() {
        val prompt = StripVerification.prompt(3, LabItemSpecs.CHILD_PUGH)
        assertEquals(1, Regex("""(?m)^PTP = """).findAll(prompt).count())
        assertEquals(4, Regex("""(?m)^\w+ \| #<strip number>""").findAll(prompt).count())
    }

    @Test
    fun bloodGasAnswerInKpaIsConverted() {
        val strip = listOf(row("pCO2 5.33 kPa", 0))
        val found = StripVerification.interpret("PCO2 | #1 | 5.33 kPa", strip, LabItemSpecs.BLOOD_GAS)
        assertEquals(40.0, found["PCO2"]!!.value, 0.05)
    }

    @Test
    fun madeUpValueIsNotPrintedInRow() {
        // 実機で MedGemma が pH の行（#1）から PCO2 = 43 と答えた
        val strip = listOf(row("pH 7.402", 0), row("Na 140.2 mmol/L", 1))
        val found = StripVerification.interpret("PH | #1 | 7.402\nPCO2 | #1 | 43 |", strip, LabItemSpecs.BLOOD_GAS)
        assertEquals(true, StripVerification.printedInRow(found["PH"]!!))
        assertEquals(false, StripVerification.printedInRow(found["PCO2"]!!))
    }

    @Test
    fun ignoresNaAndUnknownStrip() {
        val found = StripVerification.interpret("TBIL | #9 | 0.6 mg/dL\nALB | NA | NA", rows.take(3), LabItemSpecs.CHILD_PUGH)
        assertNull(found["TBIL"])
        assertNull(found["ALB"])
    }

    @Test
    fun answerPatternOnlyForHandwriting() {
        org.junit.Assert.assertNull(StripVerification.answerPattern(LabItemSpecs.BLOOD_GAS))
        val pattern = Regex(StripVerification.answerPattern(com.keiichi.medguidelines.data.BodySizeSpecs.ALL)!!)
        org.junit.Assert.assertTrue(pattern.matches("HEIGHT | #3 | 171.5 cm\nWEIGHT | NA | NA"))
        org.junit.Assert.assertFalse(pattern.matches("The user wants me to extract the height"))
    }
}
