package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.fromSignedYear
import com.keiichi.medguidelines.data.historicalEras
import com.keiichi.medguidelines.data.modernEras
import com.keiichi.medguidelines.data.searchEras
import com.keiichi.medguidelines.data.toSignedYear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoricalEraConverterTest {
    private fun search(query: String) =
        searchEras(query).map { Triple(it.era.name, it.eraYear, it.westernYear) }

    @Test
    fun eraYearToWesternYear() {
        assertEquals(listOf(Triple("天保", 8, 1837)), search("天保8"))
        assertEquals(listOf(Triple("天保", 8, 1837)), search(" 天保　８年 "))
        assertEquals(listOf(Triple("慶応", 4, 1868)), search("慶應4年"))
        assertEquals(listOf(Triple("大化", 1, 645)), search("大化元年"))
        assertEquals(listOf(Triple("推古天皇", 1, 593)), search("推古1"))
        // 天平勝宝などは含めない
        assertEquals(listOf(Triple("天平", 5, 733)), search("天平5"))
    }

    @Test
    fun westernYearToEraYear() {
        assertEquals(listOf(Triple("天保", 8, 1837)), search("1837"))
        // 改元の年は両方
        assertEquals(listOf(Triple("慶応", 1, 1865), Triple("元治", 2, 1865)), search("西暦1865年"))
        assertEquals(listOf(Triple("明治", 1, 1868), Triple("慶応", 4, 1868)), search("1868"))
        assertEquals(listOf(Triple("神武天皇", 1, -659)), search("紀元前660年"))
        // 1/1 に改元したので宝亀12年はない
        assertEquals(listOf(Triple("天応", 1, 781)), search("781"))
    }

    @Test
    fun northernAndSouthernCourts() {
        assertEquals(
            setOf(Triple("延元", 5, 1340), Triple("興国", 1, 1340), Triple("暦応", 3, 1340)),
            search("1340").toSet()
        )
        assertEquals(setOf(Triple("元中", 9, 1392), Triple("明徳", 3, 1392)), search("1392").toSet())
        assertEquals(listOf(Triple("明徳", 4, 1393)), search("1393"))
    }

    private fun names(query: String) = searchEras(query).map { it.era.name }

    @Test
    fun readingsAreSearchable() {
        assertEquals(listOf(Triple("天保", 8, 1837)), search("てんぽう8"))
        assertEquals(listOf(Triple("天保", 8, 1837)), search("テンポウ８ねん"))
        assertEquals(Triple("慶応", 1, 1865), search("けいおうがんねん").first())
        assertEquals(listOf(Triple("天平", 5, 733)), search("てんぴょう5"))
        assertEquals(Triple("昭和", 50, 1975), search("しょうわ50").single())
        assertEquals("推古天皇", names("すいこてんのう").single())
        // 入力の途中
        assertTrue("天保" in names("てんp"))
        assertTrue("天保" in names("てんぽ"))
    }

    @Test
    fun katakanaAndRomajiAreSearchable() {
        assertEquals("天保", names("テンポウ").first())
        assertEquals("天保", names("ﾃﾝﾎﾟｳ").first())
        assertEquals("昭和", names("ショーワ").first())
        listOf("tenpo8", "tempo 8", "Tenpō 8", "tenpou8nen", "TENPOU8", "tennpou8").forEach {
            assertEquals(it, listOf(Triple("天保", 8, 1837)), search(it))
        }
        mapOf(
            "showa" to "昭和", "syouwa" to "昭和", "Shōwa" to "昭和", "taisho" to "大正", "meiji" to "明治",
            "meizi" to "明治", "keio" to "慶応", "Keiō" to "慶応", "kan'ei" to "寛永", "kanei" to "寛永",
            "Jōkyō" to "貞享", "jokyo" to "貞享", "Kōō" to "康応", "koou" to "康応", "bunji" to "文治",
            "chotoku" to "長徳", "tyoutoku" to "長徳", "fukko" to null, "suiko tenno" to "推古天皇",
        ).forEach { (query, name) -> assertEquals(query, name, names(query).firstOrNull()) }
        assertEquals(Triple("慶応", 1, 1865), search("keio gannen").first())
        // 西暦・紀元前の指定は年のまま
        assertEquals(listOf(Triple("神武天皇", 1, -659)), search("BC660"))
        assertEquals(listOf(Triple("天保", 8, 1837)), search("AD1837"))
    }

    @Test
    fun inaccurateReadingsAreSearchableToo() {
        mapOf(
            "てんほう" to "天保", "てんぽー" to "天保", "ほうりゃく" to "宝暦", "めいりゃく" to "明暦",
            "てんもん" to "天文", "きょうほ" to "享保", "げんわ" to "元和", "ていおう" to "貞応",
            "かじょう" to "嘉祥", "かしょう" to "嘉祥", "じょうがん" to "貞観", "ていかん" to "貞観",
            "ぶんち" to "文治", "あんわ" to "安和", "てんちてんのう" to "天智天皇", "げんけい" to "元慶",
        ).forEach { (reading, name) -> assertTrue("$reading $name ${names(reading)}", name in names(reading)) }
    }

    @Test
    fun accurateReadingsComeFirst() {
        assertEquals("天保", names("てんぽう").first())
        assertEquals("明治", names("めいじ").first())
        assertEquals("昭和", names("しょうわ").first())
        assertTrue(names("ぬるぽ").isEmpty())
    }

    @Test
    fun everyEraIsFoundByEachOfItsReadings() {
        historicalEras.forEach { era ->
            (era.reading.split("・") + era.looseReadings.split(" ").filter { it.isNotEmpty() }).forEach {
                assertTrue("$it ${era.name}", era.name in names(it))
            }
            assertTrue(era.name, era.reading.all { it in 'ぁ'..'ゖ' || it == '・' })
        }
    }

    @Test
    fun tableIsConsistent() {
        historicalEras.forEach { assertTrue(it.name, it.startYear <= it.endYear) }
        assertEquals(historicalEras.size, historicalEras.map { it.name }.toSet().size)
        // 749年は2度改元した
        assertEquals(
            listOf(Triple("天平勝宝", 1, 749), Triple("天平感宝", 1, 749), Triple("天平", 21, 749)),
            search("749")
        )
    }

    @Test
    fun modernErasAreSearchableToo() {
        assertEquals(listOf(Triple("昭和", 50, 1975)), search("昭和50"))
        assertEquals(listOf(Triple("令和", 8, 2026)), search("2026"))
        assertEquals(listOf(Triple("大正", 1, 1912), Triple("明治", 45, 1912)), search("1912"))
    }

    @Test
    fun westernYearToYearOfOneEra() {
        fun eraYear(name: String, year: Int) =
            (historicalEras + modernEras).first { it.name == name }.eraYearIn(year)
        assertEquals(1, eraYear("天保", 1830))
        assertEquals(15, eraYear("天保", 1844))
        assertEquals(null, eraYear("天保", 1829))
        assertEquals(null, eraYear("天保", 1845))
        assertEquals(8, eraYear("令和", 2026))
    }

    @Test
    fun yearsBeforeChristAreNegative() {
        // 神武天皇元年は紀元前660年
        assertEquals(-660, toSignedYear(-659))
        assertEquals(-1, toSignedYear(0))
        assertEquals(1, toSignedYear(1))
        assertEquals(null, fromSignedYear(0))
        for (year in -659..100) assertEquals(year, fromSignedYear(toSignedYear(year)))
    }

    @Test
    fun yearsOutsideTheEraAreNotFound() {
        listOf("天保16", "天保0", "慶応5", "昭和65", "-660", "ぬるぽ", "xyz").forEach {
            assertTrue(it, searchEras(it).isEmpty())
        }
    }

    @Test
    fun everyYearHasAnEraAndRoundTrips() {
        for (year in -659..2100) {
            val matches = searchEras(year.toString())
            assertTrue("$year", matches.isNotEmpty())
            matches.forEach {
                assertEquals(year, it.westernYear)
                val back = searchEras("${it.era.name}${it.eraYear}年")
                assertTrue("$year ${it.era.name}", it in back)
            }
        }
    }

    @Test
    fun blankListsAllErasNewestFirst() {
        val all = searchEras("")
        assertEquals(historicalEras.size, all.size)
        assertEquals("慶応", all.first().era.name)
        assertEquals("神武天皇", all.last().era.name)
    }
}
