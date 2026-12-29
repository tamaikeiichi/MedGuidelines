package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.BloodGasFinding.*
import com.keiichi.medguidelines.data.BloodGasJudgement
import org.junit.Assert.assertEquals
import org.junit.Test

class BloodGasJudgementTest {
    private val none = Double.NaN

    private fun judge(
        ph: Double, paCo2: Double, hco3: Double,
        paO2: Double = 90.0, na: Double = 140.0, cl: Double = 104.0, albumin: Double = 4.0,
    ) = BloodGasJudgement.judge(ph, paO2, paCo2, hco3, na, cl, albumin)

    @Test
    fun veryLowHco3WithoutPaco2() = assertEquals(
        listOf(Acidemia, MetabolicAcidosis, CompensationNeedsPaco2, AlbuminMissing, HighAnionGap),
        judge(7.105, none, 0.3, na = 125.0, cl = 101.0, albumin = none),
    )

    @Test
    fun missingValuesAreNotTreatedAsNormal() {
        assertEquals(listOf(PhMissing), judge(none, 40.0, 24.0))
        assertEquals(listOf(Acidemia, Hco3Missing), judge(7.1, none, none))
        assertEquals(listOf(Alkalemia, Paco2Missing), judge(7.5, none, 24.0))
        assertEquals(listOf(Hco3Missing), judge(7.4, 40.0, none))
        assertEquals(listOf(Paco2Missing), judge(7.4, none, 24.0))
        assertEquals(listOf(Acidemia, MetabolicAcidosis, AnionGapNeedsNaCl), judge(7.27, 26.0, 11.6, cl = none))
        assertEquals(listOf(Acidemia, RespiratoryAcidosis, AcuteRespiratoryAcidosis, Pao2Missing), judge(7.24, 60.0, 26.0, paO2 = none))
        // 入力欄を消すと 0 になる
        assertEquals(listOf(Acidemia, Hco3Missing), judge(7.1, 40.0, 0.0))
    }

    @Test
    fun warnsWhenPhDoesNotMatch() {
        assertEquals(listOf(Inconsistent, Acidemia), judge(7.1, 40.0, 24.0))
        assertEquals(listOf(Inconsistent, Alkalemia), judge(7.6, 40.0, 24.0))
        assertEquals(listOf(Inconsistent), judge(7.4, 80.0, 24.0))
        // 軽いずれは矛盾ではない
        assertEquals(listOf(Acidemia, CauseUndetermined), judge(7.37, 41.0, 23.0))
    }

    @Test
    fun completeValuesAsBefore() {
        assertEquals(emptyList<Any>(), judge(7.41, 40.0, 24.0))
        assertEquals(listOf(Acidemia, MetabolicAcidosis, HighAnionGap), judge(7.27, 26.0, 12.0))
        assertEquals(listOf(Acidemia, MetabolicAcidosis, NormalAnionGap), judge(7.27, 26.0, 12.0, cl = 118.0))
        assertEquals(listOf(Acidemia, MetabolicAcidosis, AdditionalRespiratoryAcidosis, HighAnionGap), judge(7.10, 40.0, 12.0))
        assertEquals(listOf(Acidemia, MetabolicAcidosis, AdditionalRespiratoryAlkalosis, HighAnionGap), judge(7.37, 21.0, 12.0))
        assertEquals(listOf(Acidemia, RespiratoryAcidosis, ChronicRespiratoryAcidosis, AaDifference), judge(7.34, 60.0, 33.0))
        assertEquals(listOf(Alkalemia, MetabolicAlkalosis), judge(7.48, 48.0, 35.0))
        assertEquals(listOf(Alkalemia, RespiratoryAlkalosis, AcuteRespiratoryAlkalosis, AaDifference), judge(7.50, 25.0, 19.5))
        assertEquals(listOf(MetabolicAlkalosisAndRespiratoryAcidosis), judge(7.40, 60.0, 36.0))
        assertEquals(listOf(MetabolicAcidosisAndRespiratoryAlkalosis), judge(7.40, 20.0, 12.0))
    }
}
