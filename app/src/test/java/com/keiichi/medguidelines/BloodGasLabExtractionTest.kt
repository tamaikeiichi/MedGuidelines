package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.LabRowExtractor
import com.keiichi.medguidelines.data.OcrRow
import com.keiichi.medguidelines.data.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BloodGasLabExtractionTest {

    private fun rows(vararg lines: String): List<OcrRow> = lines.mapIndexed { y, line ->
        OcrRow(line.split(" ").filter { it.isNotEmpty() }.mapIndexed { x, word ->
            OcrWord(word, Box(x * 100f, y * 40f, x * 100f + 90f, y * 40f + 30f))
        })
    }

    private fun extract(vararg lines: String) = LabRowExtractor.extract(rows(*lines), LabItemSpecs.BLOOD_GAS)

    @Test
    fun readsAnalyzerPrintout() {
        // 血液ガス分析装置の印字（英語）。sO2・標準 HCO3・BE などの紛らわしい行を含む
        val found = extract(
            "Blood Gas Values",
            "pH 7.312 [7.350 - 7.450]",
            "pCO2 52.4 mmHg [35.0 - 48.0]",
            "pO2 68.0 mmHg [83.0 - 108]",
            "Oximetry Values",
            "sO2 91.2 %",
            "Electrolyte Values",
            "cK+ 4.3 mmol/L",
            "cNa+ 138 mmol/L",
            "cCl- 101 mmol/L",
            "Oxygen Status",
            "pO2(A-a)(T) 35.1 mmHg",
            "Acid Base Status",
            "cHCO3-(P,st)c 23.1 mmol/L",
            "cHCO3-(P)c 25.9 mmol/L",
            "cBase(Ecf)c 0.4 mmol/L",
        )
        assertEquals(7.312, found["PH"]!!.value, 1e-9)
        assertEquals(52.4, found["PCO2"]!!.value, 1e-9)
        assertEquals(68.0, found["PO2"]!!.value, 1e-9)
        assertEquals(25.9, found["HCO3"]!!.value, 1e-9) // 標準 HCO3 (P,st) ではなく実測
        assertEquals(138.0, found["NA"]!!.value, 1e-9)
        assertEquals(4.3, found["K"]!!.value, 1e-9)
        assertEquals(101.0, found["CL"]!!.value, 1e-9)
        assertNull(found["ALB"])
    }

    @Test
    fun readsJapaneseReport() {
        val found = extract(
            "pH 7.452",
            "PaCO2 32.1 mmHg",
            "PaO2 82.5 mmHg",
            "HCO3 22.0 mEq/L",
            "Na ナトリウム 135 mEq/L 138-145",
            "K カリウム 3.6 mEq/L 3.6-4.8",
            "Cl クロール 98 mEq/L 101-108",
            "Alb アルブミン 3.4 g/dL 4.1-5.1",
        )
        assertEquals(7.452, found["PH"]!!.value, 1e-9)
        assertEquals(32.1, found["PCO2"]!!.value, 1e-9)
        assertEquals(82.5, found["PO2"]!!.value, 1e-9)
        assertEquals(22.0, found["HCO3"]!!.value, 1e-9)
        assertEquals(135.0, found["NA"]!!.value, 1e-9)
        assertEquals(3.6, found["K"]!!.value, 1e-9)
        assertEquals(98.0, found["CL"]!!.value, 1e-9)
        assertEquals(3.4, found["ALB"]!!.value, 1e-9)
    }

    @Test
    fun ocrReadsLetterOAsZero() {
        // 実機の ML Kit が返した読み
        val found = extract(
            "pC02 52.4 mmHg [35.0 - 48.0]", "p02 68.0 mmHg [83.0 - 108]", "s02 91.2 [95.0 - 99.0]",
            "p02 (A-a) (T) 35.1 mmHg", "cHC03- (P,st) c 23.1 mmol/L", "cHC03- (P)c 25.9 mmol/L",
            "PaC02 32.1 mmHg", "Sa02 96.1 %",
        )
        assertEquals(52.4, found["PCO2"]!!.value, 1e-9)
        assertEquals(68.0, found["PO2"]!!.value, 1e-9)
        assertEquals(25.9, found["HCO3"]!!.value, 1e-9)
    }

    @Test
    fun rapidPointThermalPrintoutAsReadByOcr() {
        // 実機で RAPIDPoint 500 の感熱紙を撮ったときの ML Kit の読み方（数値は変えてある）。
        // 下付きの ₂ ₃ が「,」「」」に、Cl の l が落ち、K+ の + が * になる
        val found = extract(
            "RAPIDPoint® 500",
            "サ/エンキイコウ37.0°C",
            "pH 7.402",
            "pCO, 41.5 mmHg",
            "pO」 88.0 mmHg",
            "HCO, act 23.9 、 mmoltし",
            "BE(B) ー0.2 mmol/ L",
            "ctCO, 25.1 mmol /L",
            "FO,Hb 95.0",
            "0,SAT(est) 96.0",
            "Na 140.2 mmol/L",
            "K* 4.05 mmol / L",
            "Cat 4.4 mg-/ dL.",
            "C 104 mmol/ L",
            "AnGap 12.0 mmal/ L",
        )
        assertEquals(7.402, found["PH"]!!.value, 1e-9)
        assertEquals(41.5, found["PCO2"]!!.value, 1e-9)
        assertEquals(88.0, found["PO2"]!!.value, 1e-9)
        assertEquals(23.9, found["HCO3"]!!.value, 1e-9)
        assertEquals(140.2, found["NA"]!!.value, 1e-9)
        assertEquals(4.05, found["K"]!!.value, 1e-9)
        assertEquals(104.0, found["CL"]!!.value, 1e-9)
    }

    @Test
    fun otherGarbledSubscriptsAndDroppedH() {
        // 2 回目の撮影での ML Kit の読み方（数値は変えてある）
        val found = extract("pCOょ 41.5 mmHg", "co, act 23.9 mmoll L", "ctCO, 25.1 mmol / L")
        assertEquals(41.5, found["PCO2"]!!.value, 1e-9)
        assertEquals(23.9, found["HCO3"]!!.value, 1e-9)
    }

    @Test
    fun latinOcrReadsSubscriptTwoAsA() {
        assertEquals(88.0, extract("pOa 88.0 mmHg")["PO2"]!!.value, 1e-9)
        assertNull(extract("pOa 88.0 mmHg", "pCOat 41.5 mmHg")["PCO2"])
    }

    @Test
    fun loneCWithoutUnitIsNotChloride() {
        assertNull(extract("C 104")["CL"])
    }

    @Test
    fun convertsKpaToMmHg() {
        val found = extract("pCO2 5.33 kPa", "pO2 12.0 kPa")
        assertEquals(40.0, found["PCO2"]!!.value, 0.05)
        assertEquals(5.33, found["PCO2"]!!.printed, 1e-9)
        assertEquals(90.0, found["PO2"]!!.value, 0.05)
    }

    @Test
    fun subscriptTwoIsNormalized() {
        // OCR が「CO₂」の下付き文字のまま返すことがある
        assertEquals(40.0, extract("PaCO₂ 40.0 mmHg")["PCO2"]!!.value, 1e-9)
    }

    @Test
    fun urineElectrolytesAreNotSerum() {
        val found = extract("尿Na 60 mEq/L", "Na 140 mEq/L")
        assertEquals(140.0, found["NA"]!!.value, 1e-9)
    }

    @Test
    fun implausiblePhIsRejected() {
        assertNull(extract("pH 6.0")["PH"])
    }

    @Test
    fun readsVeryLowHco3AndSkipsMaskedValues() {
        // 測定範囲外の項目は「**.*」と印字される
        val found = extract(
            "pH 7.105 L",
            "pCO2 **.* mmHg ---",
            "pO2 181.0 mmHg H",
            "Na 125.0 mEq/L L",
            "K 3.80 mEq/L",
            "Cl 101.0 mEq/L",
            "HCO3-act 0.3 mmol/L",
            "HCO3-std **.* mmol/L",
            "ctCO2(P) 0.3 mmol/L",
            "pO2(A-a) ***.* mmHg",
        )
        assertEquals(0.3, found["HCO3"]!!.value, 1e-9)
        assertEquals(181.0, found["PO2"]!!.value, 1e-9)
        assertNull(found["PCO2"])
    }
}
