package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.BmiPercentile
import com.keiichi.medguidelines.data.BmiReference
import com.keiichi.medguidelines.data.ObesityClass
import com.keiichi.medguidelines.data.calculateBodyMassIndex
import com.keiichi.medguidelines.data.obesityClassOf
import com.keiichi.medguidelines.data.densityAt
import com.keiichi.medguidelines.data.percentileOf
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyMassIndexCalculatorTest {
    @Test
    fun bmiAndStandardWeight() {
        val result = calculateBodyMassIndex(height = 160.0, weight = 64.0)!!
        assertEquals(25.0, result.bmi, 1e-9)
        // 22 × 1.6 × 1.6
        assertEquals(56.32, result.standardWeight, 1e-9)
        assertEquals((64.0 - 56.32) / 56.32 * 100, result.obesityDegree, 1e-9)
        // 計算誤差で 24.999… になるが，表示と同じ 25.0 として肥満（1度）
        assertEquals(ObesityClass.OBESITY1, result.obesityClass)
        assertEquals(47.36, result.normalWeightLower, 1e-9)
        assertEquals(64.0, result.normalWeightUpper, 1e-9)
    }

    @Test
    fun missingInputGivesNull() {
        assertNull(calculateBodyMassIndex(height = 0.0, weight = 60.0))
        assertNull(calculateBodyMassIndex(height = 165.0, weight = 0.0))
    }

    @Test
    fun obesityClassBoundaries() {
        assertEquals(ObesityClass.UNDERWEIGHT, obesityClassOf(18.49))
        assertEquals(ObesityClass.NORMAL, obesityClassOf(18.5))
        assertEquals(ObesityClass.NORMAL, obesityClassOf(24.99))
        assertEquals(ObesityClass.OBESITY1, obesityClassOf(25.0))
        assertEquals(ObesityClass.OBESITY2, obesityClassOf(30.0))
        assertEquals(ObesityClass.OBESITY3, obesityClassOf(35.0))
        assertEquals(ObesityClass.OBESITY4, obesityClassOf(40.0))
    }

    private fun within(percentile: BmiPercentile): Double =
        (percentile as BmiPercentile.Within).value

    /** なめらかにしても，曲線の下の面積は両端の区分を除いた割合とほぼ同じ */
    @Test
    fun smoothedDensityKeepsArea() {
        for (reference in listOf(BmiReference.JAPAN, BmiReference.UNITED_STATES)) {
            for (isFemale in listOf(false, true)) {
                val distribution = reference.distribution(isFemale)
                val from = distribution.points.first().first
                val to = distribution.points.last().first
                val steps = 2000
                val dx = (to - from) / steps
                val area = (0 until steps).sumOf { distribution.densityAt(from + (it + 0.5) * dx) * dx }
                val expected = 1 - distribution.lowerTailShare - distribution.upperTailShare
                assertEquals("$reference $isFemale", expected, area, 0.01)
            }
        }
    }

    @Test
    fun japanPercentile() {
        val male = BmiReference.JAPAN.distribution(isFemale = false)
        val female = BmiReference.JAPAN.distribution(isFemale = true)
        // 令和5年 第16表: 男性で BMI 22 未満は 1953 人中 661 人，女性は 2217 人中 1185 人
        assertEquals(661.0 / 1953 * 100, within(male.percentileOf(22.0)), 1e-9)
        assertEquals(1185.0 / 2217 * 100, within(female.percentileOf(22.0)), 1e-9)
        // 24-25 の区分（202 人）の真ん中
        assertEquals((1150.0 + 101) / 1953 * 100, within(male.percentileOf(24.5)), 1e-9)
        // 15 未満は 1 人，35 以上は 12 人
        assertEquals(BmiPercentile.Below(1.0 / 1953 * 100), male.percentileOf(14.0))
        assertEquals(BmiPercentile.Above((1953.0 - 12) / 1953 * 100), male.percentileOf(36.0))
    }

    @Test
    fun usPercentile() {
        val male = BmiReference.UNITED_STATES.distribution(isFemale = false)
        val female = BmiReference.UNITED_STATES.distribution(isFemale = true)
        // 公表された百分位（Vital Health Stat 3(50) Table 10）と合うこと。1 刻みの区分の中は一様とみなすので少しずれる
        val percentiles = listOf(5, 10, 15, 25, 50, 75, 85, 90, 95)
        listOf(20.9, 22.3, 23.4, 24.9, 28.2, 32.6, 35.1, 37.8, 42.1).zip(percentiles)
            .forEach { (bmi, p) -> assertEquals("male $bmi", p.toDouble(), within(male.percentileOf(bmi)), 1.0) }
        listOf(19.7, 21.5, 22.4, 24.1, 28.3, 34.4, 38.4, 40.9, 44.9).zip(percentiles)
            .forEach { (bmi, p) -> assertEquals("female $bmi", p.toDouble(), within(female.percentileOf(bmi)), 1.0) }
        assertEquals(0.80, (male.percentileOf(17.0) as BmiPercentile.Below).value, 1e-9)
        assertEquals(100 - 5.08, (female.percentileOf(46.0) as BmiPercentile.Above).value, 1e-9)
    }

    @Test
    fun europePercentile() {
        val female = BmiReference.EUROPE.distribution(isFemale = true)
        // EU-SILC 2025 EU27 女性: 18.5未満 2.9%，18.5以上25未満 52.5%，25以上30未満 29.3%，30以上 15.3%（計 100.0）
        assertEquals(2.9 + 52.5, within(female.percentileOf(25.0)), 1e-9)
        val above = female.percentileOf(31.0) as BmiPercentile.Above
        assertEquals(2.9 + 52.5 + 29.3, above.value, 1e-9)
        assertEquals(0.153, female.upperTailShare, 1e-9)
    }

    @Test
    fun allDistributionsAreValid() {
        BmiReference.entries.forEach { reference ->
            listOf(false, true).forEach { isFemale ->
                val distribution = reference.distribution(isFemale)
                assertTrue(distribution.lowerTailShare >= 0.0)
                assertTrue(distribution.upperTailShare >= 0.0)
            }
        }
    }

    @Test
    fun localeDecidesTopReference() {
        assertEquals(BmiReference.JAPAN, BmiReference.topFor(Locale.JAPAN))
        assertEquals(BmiReference.JAPAN, BmiReference.topFor(Locale.JAPANESE))
        assertEquals(BmiReference.UNITED_STATES, BmiReference.topFor(Locale.US))
        assertEquals(BmiReference.EUROPE, BmiReference.topFor(Locale.GERMANY))
        assertEquals(BmiReference.EUROPE, BmiReference.topFor(Locale.UK))
        assertEquals(BmiReference.UNITED_STATES, BmiReference.topFor(Locale.CHINA))
        assertEquals(
            listOf(BmiReference.UNITED_STATES, BmiReference.JAPAN),
            BmiReference.orderFor(Locale.FRANCE)
        )
        assertEquals(
            listOf(BmiReference.JAPAN, BmiReference.UNITED_STATES),
            BmiReference.orderFor(Locale.JAPAN)
        )
    }

    @Test
    fun blankValueGivesNoResult() {
        org.junit.Assert.assertNull(com.keiichi.medguidelines.data.calculateBodyMassIndex(Double.NaN, 60.0))
        org.junit.Assert.assertNull(com.keiichi.medguidelines.data.calculateBodyMassIndex(165.0, Double.NaN))
    }
}
