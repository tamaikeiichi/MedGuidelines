package com.keiichi.medguidelines.data

import kotlin.math.exp
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

// 肥満度分類と標準体重は日本肥満学会の基準（肥満症診療ガイドライン2022，厚生労働省 健康ネット）

/** 日本肥満学会の肥満度分類 */
enum class ObesityClass {
    UNDERWEIGHT,  // 18.5未満
    NORMAL,       // 18.5以上25未満
    OBESITY1,     // 25以上30未満
    OBESITY2,     // 30以上35未満
    OBESITY3,     // 35以上40未満
    OBESITY4      // 40以上
}

data class BodyMassIndexResult(
    val bmi: Double,
    val standardWeight: Double,
    /** 肥満度（%）=（実体重 − 標準体重）/ 標準体重 × 100 */
    val obesityDegree: Double,
    val obesityClass: ObesityClass,
    /** 普通体重（BMI 18.5以上25未満）になる体重の範囲（kg） */
    val normalWeightLower: Double,
    val normalWeightUpper: Double
)

/** 標準体重を決める BMI。最も病気が少ないとされる値 */
const val STANDARD_BMI = 22.0

fun obesityClassOf(bmi: Double): ObesityClass = when {
    bmi < 18.5 -> ObesityClass.UNDERWEIGHT
    bmi < 25.0 -> ObesityClass.NORMAL
    bmi < 30.0 -> ObesityClass.OBESITY1
    bmi < 35.0 -> ObesityClass.OBESITY2
    bmi < 40.0 -> ObesityClass.OBESITY3
    else -> ObesityClass.OBESITY4
}

/** height: cm，BMI から体重（kg）を出す */
fun weightForBmi(height: Double, bmi: Double): Double {
    val heightMeter = height / 100.0
    return bmi * heightMeter * heightMeter
}

/** 小数第2位を四捨五入する（画面の表示と同じ） */
fun roundBmi(bmi: Double): Double = BigDecimal(bmi).setScale(1, RoundingMode.HALF_UP).toDouble()

/** height: cm, weight: kg。身長か体重が0以下なら null */
fun calculateBodyMassIndex(height: Double, weight: Double): BodyMassIndexResult? {
    // 未入力（NaN）も計算しない
    if (!(height > 0.0 && weight > 0.0)) return null
    val bmi = bodyMassIndex(height, weight) ?: return null
    val standardWeight = weightForBmi(height, STANDARD_BMI)
    return BodyMassIndexResult(
        bmi = bmi,
        standardWeight = standardWeight,
        obesityDegree = (weight - standardWeight) / standardWeight * 100.0,
        // 160 cm・64 kg の BMI が 24.999… になるように誤差が出るので，表示と同じ小数1桁に丸めて判定する
        obesityClass = obesityClassOf(roundBmi(bmi)),
        normalWeightLower = weightForBmi(height, 18.5),
        normalWeightUpper = weightForBmi(height, 25.0)
    )
}

/**
 * BMI の分布を「この BMI より小さい人の割合」の点の列で表す（累積分布）。
 * 点と点の間では一様に分布すると見なす。最初の点より下と最後の点より上は
 * 範囲が分からない区分（日本の「15未満」，米国の「45以上」など）。
 */
data class BmiCumulativeDistribution(val points: List<Pair<Double, Double>>) {
    init {
        require(points.size >= 2)
        require(points.zipWithNext().all { (a, b) -> a.first < b.first && a.second <= b.second })
    }

    val lowerTailShare: Double get() = points.first().second
    val upperTailShare: Double get() = 1.0 - points.last().second
}

sealed interface BmiPercentile {
    /** 下から value パーセンタイル */
    data class Within(val value: Double) : BmiPercentile
    /** 最初の点より下: value パーセンタイル未満 */
    data class Below(val value: Double) : BmiPercentile
    /** 最後の点より上: value パーセンタイルより上 */
    data class Above(val value: Double) : BmiPercentile
}

fun BmiCumulativeDistribution.percentileOf(bmi: Double): BmiPercentile {
    val first = points.first()
    val last = points.last()
    if (bmi < first.first) return BmiPercentile.Below(first.second * 100)
    if (bmi > last.first) return BmiPercentile.Above(last.second * 100)
    val (lower, upper) = points.zipWithNext().first { (_, b) -> bmi <= b.first }
    val fraction = (bmi - lower.first) / (upper.first - lower.first)
    return BmiPercentile.Within((lower.second + (upper.second - lower.second) * fraction) * 100)
}

/** 密度をなめらかにする幅（ロジスティック分布の尺度。標準偏差は約1.1） */
private const val SMOOTHING_SCALE = 0.6

/**
 * BMI 1 あたりの割合（密度）を，区分ごとの密度の重み付き平均でなめらかにしたもの。
 * 重みは bmi を中心とするロジスティック分布が各区分に入る割合。両端の開いた区分は使わない。
 */
fun BmiCumulativeDistribution.densityAt(bmi: Double): Double {
    fun kernelCdf(edge: Double) = 1 / (1 + exp(-(edge - bmi) / SMOOTHING_SCALE))
    var weighted = 0.0
    var totalWeight = 0.0
    points.zipWithNext().forEach { (lower, upper) ->
        val weight = kernelCdf(upper.first) - kernelCdf(lower.first)
        weighted += weight * (upper.second - lower.second) / (upper.first - lower.first)
        totalWeight += weight
    }
    return weighted / totalWeight
}

/** 区分ごとの人数（両端は開いた区分）から累積分布を作る。edges は区分の境界 */
private fun cumulativeFromCounts(edges: List<Double>, counts: List<Number>): BmiCumulativeDistribution {
    require(counts.size == edges.size + 1)
    val values = counts.map { it.toDouble() }
    val total = values.sum()
    var running = 0.0
    val points = edges.mapIndexed { index, edge ->
        running += values[index]
        edge to running / total
    }
    return BmiCumulativeDistribution(points)
}

/** 分布の出典。並び順は locale で決める（topFor） */
enum class BmiReference {
    JAPAN,
    UNITED_STATES,
    EUROPE;

    fun distribution(isFemale: Boolean): BmiCumulativeDistribution = when (this) {
        JAPAN -> if (isFemale) japanFemale else japanMale
        UNITED_STATES -> if (isFemale) usFemale else usMale
        EUROPE -> if (isFemale) europeFemale else europeMale
    }

    /** 実測した人数。欧州は割合しか公表されていないので null */
    fun sampleSize(isFemale: Boolean): Int? = when (this) {
        JAPAN -> if (isFemale) 2217 else 1953
        UNITED_STATES -> if (isFemale) 3249 else 2680
        EUROPE -> null
    }

    companion object {
        private val europeanCountries = setOf(
            // EU27
            "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE",
            "IT", "LV", "LT", "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE",
            // EU 以外の欧州
            "GB", "CH", "NO", "IS", "LI"
        )

        /** 一番上に出す分布。日本と欧州以外は米国にする */
        fun topFor(locale: Locale): BmiReference = when {
            locale.country == "JP" || (locale.country.isEmpty() && locale.language == "ja") -> JAPAN
            locale.country in europeanCountries -> EUROPE
            else -> UNITED_STATES
        }

        /**
         * 画面に出す分布。欧州は4区分しかなく粗いので，いまは出していない。
         * 戻すときは EUROPE を加え，画面の参考文献と bmiDistributionNote にも出典を戻す
         */
        private val shown = listOf(JAPAN, UNITED_STATES)

        /** 一番上を locale で決め，残りは 日本・米国 の順。出していない分布の地域では米国を一番上にする */
        fun orderFor(locale: Locale): List<BmiReference> {
            val top = topFor(locale).takeIf { it in shown } ?: UNITED_STATES
            return listOf(top) + shown.filter { it != top }
        }

        // 令和5年国民健康・栄養調査 第16表 BMIの分布（15歳以上，妊婦除外，実測）
        // 区分は「15未満」，15-16，…，34-35，「35以上」
        private val japanEdges = (15..35).map { it.toDouble() }
        private val japanMale = cumulativeFromCounts(
            japanEdges,
            listOf(1, 3, 17, 41, 82, 124, 168, 225, 244, 245, 202, 160, 134, 97, 72, 46, 31, 19, 12, 9, 9, 12)
        )
        private val japanFemale = cumulativeFromCounts(
            japanEdges,
            listOf(5, 10, 54, 123, 168, 261, 284, 280, 231, 180, 167, 120, 82, 74, 41, 42, 20, 21, 17, 13, 2, 22)
        )

        // NHANES 2021年8月–2023年8月，20歳以上，妊婦除外，実測
        // CDC/NCHS の公開データ（DEMO_L，BMX_L）を，診察の重み（WTMEC2YR）を付けて BMI 1 刻みに集計した割合（%）。
        // 区分は「18未満」，18-19，…，44-45，「45以上」。人数（男性 2,680，女性 3,249）は
        // Fryar CD, et al. Vital Health Stat 3(50), 2025. Table 10 と一致し，百分位の差は 0.1 以内
        private val usEdges = (18..45).map { it.toDouble() }
        private val usMale = cumulativeFromCounts(
            usEdges,
            listOf(
                0.80, 0.78, 1.88, 1.59, 2.97, 4.27, 5.05, 7.70, 7.58, 7.37, 8.34, 6.26, 6.21, 5.63, 5.01,
                5.14, 4.36, 3.42, 2.95, 1.60, 1.25, 1.93, 1.25, 0.70, 0.84, 0.86, 0.33, 0.91, 3.02
            )
        )
        private val usFemale = cumulativeFromCounts(
            usEdges,
            listOf(
                1.30, 1.51, 2.87, 2.26, 4.28, 5.51, 6.28, 6.08, 6.35, 5.78, 5.76, 5.46, 5.26, 4.49, 4.01,
                2.90, 3.37, 2.89, 3.07, 2.26, 2.31, 2.24, 1.68, 2.10, 1.69, 1.55, 0.97, 0.69, 5.08
            )
        )

        // Eurostat ilc_hch10（EU-SILC），EU27（2020年以降），2025年，18歳以上，聞き取り調査（自己申告）
        // 18.5未満，18.5以上25未満，25以上30未満，30以上 の割合（%）
        private val europeEdges = listOf(18.5, 25.0, 30.0)
        private val europeMale = cumulativeFromCounts(europeEdges, listOf(1.0, 39.8, 41.9, 17.4))
        private val europeFemale = cumulativeFromCounts(europeEdges, listOf(2.9, 52.5, 29.3, 15.3))
    }
}
