package com.keiichi.medguidelines.data

import kotlin.math.abs
import kotlin.math.log10

// 判定は Berend K, et al. N Engl J Med. 2014;371(15):1434-1445 の Table 1, Figure 1, Figure 2 に準拠
// 基準値: PaCO2 40 mmHg, HCO3 24 mmol/L

/** 血液ガスの判定で画面に出すもの。並び順のまま表示する */
enum class BloodGasFinding {
    // 値が足りない・合わない
    PhMissing, Hco3Missing, Paco2Missing, CompensationNeedsPaco2, AnionGapNeedsNaCl, AlbuminMissing, Pao2Missing,
    Inconsistent, CauseUndetermined,

    Acidemia, Alkalemia,
    MetabolicAcidosis, MetabolicAlkalosis, RespiratoryAcidosis, RespiratoryAlkalosis,
    AdditionalRespiratoryAcidosis, AdditionalRespiratoryAlkalosis,
    AdditionalMetabolicAcidosis, AdditionalMetabolicAlkalosis,
    AcuteRespiratoryAcidosis, ChronicRespiratoryAcidosis,
    AcuteRespiratoryAlkalosis, ChronicRespiratoryAlkalosis,
    MetabolicAlkalosisAndRespiratoryAcidosis, MetabolicAcidosisAndRespiratoryAlkalosis,

    /** 尿アニオンギャップの入力へ進む */
    NormalAnionGap,
    HighAnionGap,

    /** 年齢の入力と A-aDO2 の判定へ進む */
    AaDifference,
}

object BloodGasJudgement {
    private const val NORMAL_HCO3 = 24.0
    private const val NORMAL_PACO2 = 40.0

    // 予測PaCO2（Winters式など）の許容幅 ±2 mmHg
    private const val EXPECTED_PACO2_TOLERANCE = 2.0

    // 印字の丸めや体温補正では、pH と計算値はここまでずれない
    private const val PH_TOLERANCE = 0.1

    /** 未入力の値は NaN（0 以下も未入力とみなす）。足りない値を正常値で補うことはしない */
    fun judge(
        ph: Double, paO2: Double, paCo2: Double, hco3: Double, na: Double, cl: Double, albumin: Double,
    ): List<BloodGasFinding> = buildList {
        val hasHco3 = hco3 > 0
        val hasPaCo2 = paCo2 > 0
        if (!(ph > 0)) {
            add(BloodGasFinding.PhMissing)
            return@buildList
        }
        val inconsistent = hasHco3 && hasPaCo2 && abs(ph - expectedPh(hco3, paCo2)) > PH_TOLERANCE
        if (inconsistent) add(BloodGasFinding.Inconsistent)

        when {
            ph < 7.38 -> {
                add(BloodGasFinding.Acidemia)
                when {
                    !hasHco3 -> add(BloodGasFinding.Hco3Missing)
                    // 代謝性アシドーシスは HCO3 <22 のみで判定する（PaCO2 >42 の合併は予測PaCO2で判定）
                    hco3 < 22 -> {
                        add(BloodGasFinding.MetabolicAcidosis)
                        // Winters式: 予測PaCO2 = 1.5 × HCO3 + 8 ± 2
                        addCompensation(paCo2, 1.5 * hco3 + 8)
                        addAnionGap(na, cl, hco3, albumin)
                    }
                    !hasPaCo2 -> add(BloodGasFinding.Paco2Missing)
                    paCo2 > 42 -> {
                        add(BloodGasFinding.RespiratoryAcidosis)
                        // PaCO2が40から10 mmHg上昇するごとのHCO3の増加量
                        val change = (hco3 - NORMAL_HCO3) / ((paCo2 - NORMAL_PACO2) / 10)
                        add(
                            when {
                                change < 1.0 -> BloodGasFinding.AdditionalMetabolicAcidosis
                                change < 4.0 -> BloodGasFinding.AcuteRespiratoryAcidosis
                                change <= 5.0 -> BloodGasFinding.ChronicRespiratoryAcidosis
                                else -> BloodGasFinding.AdditionalMetabolicAlkalosis
                            }
                        )
                        add(if (paO2 > 0) BloodGasFinding.AaDifference else BloodGasFinding.Pao2Missing)
                    }
                    !inconsistent -> add(BloodGasFinding.CauseUndetermined)
                }
            }
            ph > 7.42 -> {
                add(BloodGasFinding.Alkalemia)
                when {
                    !hasHco3 -> add(BloodGasFinding.Hco3Missing)
                    // 代謝性アルカローシスは HCO3 >26 のみで判定する（PaCO2 <38 の合併は予測PaCO2で判定）
                    hco3 > 26 -> {
                        add(BloodGasFinding.MetabolicAlkalosis)
                        // 予測PaCO2 = 0.7 × (HCO3 − 24) + 40 ± 2
                        addCompensation(paCo2, 0.7 * (hco3 - NORMAL_HCO3) + NORMAL_PACO2)
                    }
                    !hasPaCo2 -> add(BloodGasFinding.Paco2Missing)
                    paCo2 < 38 -> {
                        add(BloodGasFinding.RespiratoryAlkalosis)
                        // PaCO2が40から10 mmHg低下するごとのHCO3の減少量
                        val change = (NORMAL_HCO3 - hco3) / ((NORMAL_PACO2 - paCo2) / 10)
                        add(
                            when {
                                change < 2.0 -> BloodGasFinding.AdditionalMetabolicAlkalosis
                                change < 4.0 -> BloodGasFinding.AcuteRespiratoryAlkalosis
                                change <= 5.0 -> BloodGasFinding.ChronicRespiratoryAlkalosis
                                else -> BloodGasFinding.AdditionalMetabolicAcidosis
                            }
                        )
                        add(if (paO2 > 0) BloodGasFinding.AaDifference else BloodGasFinding.Pao2Missing)
                    }
                    !inconsistent -> add(BloodGasFinding.CauseUndetermined)
                }
            }
            !hasHco3 -> add(BloodGasFinding.Hco3Missing)
            !hasPaCo2 -> add(BloodGasFinding.Paco2Missing)
            hco3 > NORMAL_HCO3 + 3 && paCo2 > NORMAL_PACO2 + 5 ->
                add(BloodGasFinding.MetabolicAlkalosisAndRespiratoryAcidosis)
            hco3 < NORMAL_HCO3 - 3 && paCo2 < NORMAL_PACO2 - 5 ->
                add(BloodGasFinding.MetabolicAcidosisAndRespiratoryAlkalosis)
        }
    }

    /** Henderson-Hasselbalch 式 */
    private fun expectedPh(hco3: Double, paCo2: Double) = 6.1 + log10(hco3 / (0.0307 * paCo2))

    private fun MutableList<BloodGasFinding>.addCompensation(paCo2: Double, expected: Double) {
        when {
            !(paCo2 > 0) -> add(BloodGasFinding.CompensationNeedsPaco2)
            paCo2 > expected + EXPECTED_PACO2_TOLERANCE -> add(BloodGasFinding.AdditionalRespiratoryAcidosis)
            paCo2 < expected - EXPECTED_PACO2_TOLERANCE -> add(BloodGasFinding.AdditionalRespiratoryAlkalosis)
        }
    }

    private fun MutableList<BloodGasFinding>.addAnionGap(na: Double, cl: Double, hco3: Double, albumin: Double) {
        if (!(na > 0 && cl > 0)) {
            add(BloodGasFinding.AnionGapNeedsNaCl)
            return
        }
        val correction = if (albumin > 0 && albumin < 3.9) 2.5 * (3.9 - albumin) else 0.0
        val anionGap = na - cl - hco3 + correction
        if (!(albumin > 0)) add(BloodGasFinding.AlbuminMissing)
        if (anionGap in 8.0..12.0) add(BloodGasFinding.NormalAnionGap)
        else if (anionGap > 12) add(BloodGasFinding.HighAnionGap)
    }
}
