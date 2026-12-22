package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.AcutePancreatitisLabExtraction
import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.LabRowExtractor
import com.keiichi.medguidelines.data.OcrRow
import com.keiichi.medguidelines.data.OcrWord
import com.keiichi.medguidelines.data.PancreatitisLabFactor
import com.keiichi.medguidelines.data.StripVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcutePancreatitisLabExtractionTest {

    private fun rows(vararg lines: String): List<OcrRow> = lines.mapIndexed { y, line ->
        OcrRow(line.split(" ").filter { it.isNotEmpty() }.mapIndexed { x, word ->
            OcrWord(word, Box(x * 100f, y * 40f, x * 100f + 90f, y * 40f + 30f))
        })
    }

    private fun extract(vararg lines: String) =
        LabRowExtractor.extract(rows(*lines), LabItemSpecs.ACUTE_PANCREATITIS)

    @Test
    fun readsJapaneseChemistryReport() {
        val found = extract(
            "項目 結果 単位 基準値",
            "UN 尿素窒素 45 mg/dL 8-20",
            "CRE クレアチニン 1.30 mg/dL 0.46-0.79",
            "eGFR 38 mL/min",
            "CK 120 U/L 41-153",
            "LD 乳酸脱水素酵素 520 H U/L 124-222",
            "Ca カルシウム 7.2 L mg/dL 8.8-10.1",
            "CRP 18.3 H mg/dL 0.00-0.14",
            "CA19-9 25 U/mL 0-37",
        )
        assertEquals(45.0, found["BUN"]!!.value, 1e-9)
        assertEquals(1.3, found["CRE"]!!.value, 1e-9)
        assertEquals(520.0, found["LDH"]!!.value, 1e-9)
        assertEquals(222.0, found["LDH"]!!.upperLimit!!, 1e-9)
        assertEquals(7.2, found["CA"]!!.value, 1e-9)
        assertEquals(18.3, found["CRP"]!!.value, 1e-9)
        assertNull(found["BE"])
    }

    @Test
    fun readsNegativeBaseExcess() {
        val found = extract(
            "pH 7.31 7.35-7.45",
            "pO2 58 mmHg 83-108",
            "BE(B) -5.2 mmol/L -2.0-+2.0",
        )
        assertEquals(-5.2, found["BE"]!!.value, 1e-9)
        assertEquals(58.0, found["PO2"]!!.value, 1e-9)
    }

    @Test
    fun baseExcessWithSpacedRangeAndUnicodeMinus() {
        assertEquals(-5.0, extract("BEecf -5.0 mmol/L -2 ~ 2")["BE"]!!.value, 1e-9)
        assertEquals(-3.4, extract("cBase(Ecf) −3.4 mmol/L")["BE"]!!.value, 1e-9)
        assertEquals(1.2, extract("BE 1.2 mmol/L")["BE"]!!.value, 1e-9)
    }

    @Test
    fun plateletUnits() {
        assertEquals(8.5, extract("PLT 血小板数 8.5 ×10^4/μL 15.8-34.8")["PLT"]!!.value, 1e-9)
        // NFKC で「10⁴」は「104」になる
        assertEquals(8.5, extract("血小板 ×10⁴/μL 8.5")["PLT"]!!.value, 1e-9)
        assertEquals(8.5, extract("PLT 85 x10^3/uL 150-400")["PLT"]!!.value, 1e-9)
        assertEquals(15.0, extract("Platelets 150 10^9/L")["PLT"]!!.value, 1e-9)
        assertEquals(12.3, extract("PLT 12.3 万/μL")["PLT"]!!.value, 1e-9)
        // 単位が読めないとき
        assertEquals(12.3, extract("PLT 12.3")["PLT"]!!.value, 1e-9)
        assertEquals(23.0, extract("PLT 230")["PLT"]!!.value, 1e-9)
        assertNull(extract("MPV 10.2 fL")["PLT"])
    }

    @Test
    fun ionizedCalciumIsNotTotalCalcium() {
        assertNull(extract("Ca++ 1.12 mmol/L")["CA"])
        assertNull(extract("iCa 1.12 mmol/L")["CA"])
        assertNull(extract("Ca(7.4) 1.10 mmol/L")["CA"])
        assertNull(extract("CA 19-9 25 U/mL")["CA"])
        assertNull(extract("補正Ca 8.0 mg/dL")["CA"])
        assertEquals(2.0 * 4.008, extract("Calcium 2.0 mmol/L")["CA"]!!.value, 1e-9)
    }

    @Test
    fun crpInMgPerLiter() {
        assertEquals(18.0, extract("CRP 180 mg/L")["CRP"]!!.value, 1e-9)
    }

    @Test
    fun creatinineIsNotCkOrClearance() {
        assertNull(extract("CK クレアチンキナーゼ 120 U/L")["CRE"])
        assertNull(extract("Ccr 45 mL/min")["CRE"])
        assertNull(extract("BUN/Cre 比 20")["BUN"])
        assertEquals(2.3, extract("Cr 2.3 mg/dL")["CRE"]!!.value, 1e-9)
    }

    @Test
    fun secondSheetFillsTheRest() {
        // 1 枚目: 生化学
        val chemistry = extract("BUN 30 mg/dL", "Cr 2.1 mg/dL", "LDH 300 U/L 124-222", "CRP 3.0 mg/dL")
        var values = AcutePancreatitisLabExtraction.merge(emptyMap(), chemistry)
        val first = AcutePancreatitisLabExtraction.update(values, chemistry.keys)
        assertEquals(true, first[PancreatitisLabFactor.BUN_CR]) // Cr ≥ 2
        assertEquals(false, first[PancreatitisLabFactor.LDH]) // 300 < 444
        assertEquals(false, first[PancreatitisLabFactor.CRP])
        assertNull(first[PancreatitisLabFactor.BASE_EXCESS])

        // 2 枚目: 血液ガス。生化学の因子には触れない
        val gas = extract("pO2 55 mmHg", "BE -4.0 mmol/L")
        values = AcutePancreatitisLabExtraction.merge(values, gas)
        val second = AcutePancreatitisLabExtraction.update(values, gas.keys)
        assertEquals(
            mapOf(PancreatitisLabFactor.BASE_EXCESS to true, PancreatitisLabFactor.PAO2 to true),
            second,
        )
        assertEquals(30.0, values["BUN"]!!.value, 1e-9)
    }

    @Test
    fun ldhUsesDefaultUpperLimitWhenNotPrinted() {
        val values = extract("LDH 450 U/L")
        assertEquals(222.0, AcutePancreatitisLabExtraction.ldhUpperLimit(values), 1e-9)
        assertTrue(AcutePancreatitisLabExtraction.meets(PancreatitisLabFactor.LDH, values)!!)
        val printed = extract("LDH 450 U/L 120-245")
        assertFalse(AcutePancreatitisLabExtraction.meets(PancreatitisLabFactor.LDH, printed)!!)
    }

    @Test
    fun medGemmaAnswerKeepsMinusSign() {
        val stripRows = rows("BE(B) -5.2 mmol/L")
        val found = StripVerification.interpret(
            "BE | #1 | -5.2 mmol/L",
            stripRows,
            LabItemSpecs.ACUTE_PANCREATITIS,
        )
        assertEquals(-5.2, found["BE"]!!.value, 1e-9)
        assertTrue(StripVerification.printedInRow(found["BE"]!!))
    }
}
