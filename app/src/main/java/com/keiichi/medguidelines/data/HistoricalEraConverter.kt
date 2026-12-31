package com.keiichi.medguidelines.data

import java.text.Normalizer

enum class ImperialCourt { SOUTHERN, NORTHERN }

/**
 * 年号（大化より前などは天皇の治世）．年は西暦で，紀元前は天文学的紀年（0 = 紀元前1年）．
 * 改元のあった年は，前の年号の最後の年と次の年号の元年の両方に含まれる．
 */
data class HistoricalEra(
    val name: String,
    val startYear: Int,
    val endYear: Int,
    /** 複数の読みが伝わるものは「・」で区切る */
    val reading: String,
    /** 検索だけに使う，不正確なものも含む読み（空白区切り） */
    val looseReadings: String = "",
    val court: ImperialCourt? = null,
) {
    fun hasYear(eraYear: Int): Boolean = eraYear in 1..(endYear - startYear + 1)

    fun westernYearOf(eraYear: Int): Int = startYear + eraYear - 1

    /** 西暦 [westernYear] 年が年号の何年目か．範囲外なら null */
    fun eraYearIn(westernYear: Int): Int? = (westernYear - startYear + 1).takeIf(::hasYear)
}

/** [eraYear] は年号の何年目か．年を指定しない検索では null */
data class HistoricalEraMatch(val era: HistoricalEra, val eraYear: Int?) {
    val westernYear: Int? get() = eraYear?.let(era::westernYearOf)
}

/** 天文学的紀年（0 = 紀元前1年）を，紀元前を負の数で表す年（-1 = 紀元前1年，0年はない）にする */
fun toSignedYear(westernYear: Int): Int = if (westernYear <= 0) westernYear - 1 else westernYear

/** [toSignedYear] の逆．0 は未入力とみなして null */
fun fromSignedYear(signedYear: Int): Int? = when {
    signedYear == 0 -> null
    signedYear < 0 -> signedYear + 1
    else -> signedYear
}

/** 令和のように続いている年号の [HistoricalEra.endYear] */
const val ONGOING_ERA_END = Int.MAX_VALUE

val modernEras = listOf(
    HistoricalEra("明治", 1868, 1912, "めいじ"),
    HistoricalEra("大正", 1912, 1926, "たいしょう"),
    HistoricalEra("昭和", 1926, 1989, "しょうわ"),
    HistoricalEra("平成", 1989, 2019, "へいせい"),
    HistoricalEra("令和", 2019, ONGOING_ERA_END, "れいわ"),
)

private val oldKanji = mapOf(
    '應' to '応', '寶' to '宝', '龜' to '亀', '齊' to '斉', '曆' to '暦', '德' to '徳',
    '壽' to '寿', '萬' to '万', '祿' to '禄', '攝' to '摂', '觀' to '観',
)

private val westernYearPattern = Regex("""(?:西暦|AD)?(-?\d{1,4})年?""", RegexOption.IGNORE_CASE)
private val beforeChristPattern = Regex("""(?:紀元前|前|BC)(\d{1,4})年?""", RegexOption.IGNORE_CASE)
private val eraYearPattern = Regex("""(\D+)(\d{1,3})年?""")

/**
 * 検索のための読み．かなもローマ字も，同じローマ字の形にそろえて比べる．
 * 天皇は「天皇」を付けても付けなくてもよい．
 */
private class EraReadings(era: HistoricalEra) {
    val published = era.reading.split("・").withTennou(era).map { romajiKey(kanaToRomaji(it)) }
    val loose = (published + era.looseReadings.split(" ").filter { it.isNotEmpty() }.withTennou(era)
        .map { romajiKey(kanaToRomaji(it)) }).map(::unvoiced).distinct()

    private fun List<String>.withTennou(era: HistoricalEra) =
        if (era.name.endsWith("天皇")) this + map { it + "てんのう" } else this
}

private val eraReadings: Map<HistoricalEra, EraReadings> by lazy {
    (historicalEras + modernEras).associateWith { EraReadings(it) }
}

private val kanaRows = listOf(
    "" to "あいうえお", "k" to "かきくけこ", "g" to "がぎぐげご", "s" to "さしすせそ", "z" to "ざじずぜぞ",
    "t" to "たちつてと", "d" to "だぢづでど", "n" to "なにぬねの", "h" to "はひふへほ", "b" to "ばびぶべぼ",
    "p" to "ぱぴぷぺぽ", "m" to "まみむめも", "r" to "らりるれろ",
)
private val kanaToRomajiMap: Map<Char, String> = buildMap {
    kanaRows.forEach { (consonant, row) ->
        row.forEachIndexed { index, kana -> put(kana, consonant + "aiueo"[index]) }
    }
    putAll(mapOf('や' to "ya", 'ゆ' to "yu", 'よ' to "yo", 'わ' to "wa", 'を' to "o", 'ん' to "n"))
    putAll(mapOf('ぢ' to "zi", 'づ' to "zu"))
}
private val smallYa = mapOf('ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo")

/** 訓令式のローマ字にする．長音は「ー」のまま残す */
private fun kanaToRomaji(kana: String): String {
    val romaji = StringBuilder()
    for (char in kana) {
        val small = smallYa[char]
        if (small != null) {
            if (romaji.endsWith("i")) romaji.setLength(romaji.length - 1)
            romaji.append(small)
        } else {
            romaji.append(kanaToRomajiMap[char] ?: char)
        }
    }
    return romaji.toString()
}

private val romajiSpellings = listOf(
    "shi" to "si", "sh" to "sy", "chi" to "ti", "ch" to "ty", "tsu" to "tu", "fu" to "hu",
    "ji" to "zi", "jy" to "zy", "j" to "zy",
)

/** つづりの違い（shi・si，tempo・tenpo，ō・ou・o，n'・nn・n）をなくす */
private fun romajiKey(romaji: String): String {
    var key = Normalizer.normalize(romaji.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("([ou])[\u0302\u0304]"), "$1u")
        .replace(Regex("[^a-zー]"), "")
    romajiSpellings.forEach { (from, to) -> key = key.replace(from, to) }
    return key
        .replace(Regex("m(?=[bp])"), "n")
        .replace(Regex("nn+"), "n")
        .replace("eー", "ei")
        // 長音は1回だけ縮める（「こうおう」と「こう」は区別する）
        .replace(Regex("o[uoー]"), "o")
        .replace(Regex("u[uー]"), "u")
        .replace("ー", "")
}

/** さらに，濁点・半濁点の有無や，残った長音の違いもなくす */
private fun unvoiced(key: String): String =
    key.map { char ->
        val index = "gzdbp".indexOf(char)
        if (index >= 0) "ksthh"[index] else char
    }.joinToString("").replace(Regex("o[ou]+"), "o")

private fun katakanaToHiragana(text: String): String =
    text.map { if (it in 'ァ'..'ヶ') it - 0x60 else it }.joinToString("")

private val readingPattern = Regex("[ぁ-ゖーa-zāēīōūâêîôû'’\\-]+", RegexOption.IGNORE_CASE)

/** 読みが合う年号を，入力どおりの読みのものを先に，それぞれ新しい順に返す */
private fun findByReading(eras: List<HistoricalEra>, reading: String, wholeName: Boolean): List<HistoricalEra> {
    val key = romajiKey(kanaToRomaji(reading))
    val looseKey = unvoiced(key)
    if (key.isEmpty()) return emptyList()
    val exact = eras.filter { looseKey in eraReadings.getValue(it).loose }
    val found = if (wholeName && exact.isNotEmpty()) {
        exact
    } else {
        eras.filter { era -> eraReadings.getValue(era).loose.any { it.startsWith(looseKey) } }
    }
    return found.asReversed().sortedBy { era ->
        val readings = eraReadings.getValue(era)
        when {
            key in readings.published -> 0
            readings.published.any { it.startsWith(key) } -> 1
            looseKey in readings.loose -> 2
            else -> 3
        }
    }
}

/** 西暦 [westernYear] 年の年号を新しい順に返す */
fun erasInWesternYear(westernYear: Int): List<HistoricalEraMatch> =
    (historicalEras + modernEras).mapNotNull { era ->
        era.eraYearIn(westernYear)?.let { HistoricalEraMatch(era, it) }
    }.asReversed()

/**
 * 「1837」「天保8」「天保」「てんぽう8」「tenpo 8」「紀元前660」のような入力から，年号を新しい順に探す．
 * 読みは，濁点や長音の違い，よくある読み違いがあっても引ける．
 * 空欄なら明治より前のすべての年号を返す（明治以降は画面の上に入力欄があるため）．
 */
fun searchEras(query: String): List<HistoricalEraMatch> {
    val eras = if (query.isBlank()) historicalEras else historicalEras + modernEras
    val normalized = Normalizer.normalize(query, Normalizer.Form.NFKC)
        .filterNot { it.isWhitespace() }
        .map { oldKanji[it] ?: it }
        .joinToString("")
    val text = katakanaToHiragana(normalized)
        .replace("元年", "1年")
        .replace(Regex("がんねん$"), "1年")
        .replace(Regex("""(\d)ねん$"""), "$1年")
        .replace(Regex("gannen$", RegexOption.IGNORE_CASE), "1年")
        .replace(Regex("""(\d)nen$""", RegexOption.IGNORE_CASE), "$1年")

    val westernYear = beforeChristPattern.matchEntire(text)?.let { 1 - it.groupValues[1].toInt() }
        ?: westernYearPattern.matchEntire(text)?.groupValues?.get(1)?.toInt()
    if (westernYear != null) {
        return erasInWesternYear(westernYear)
    }

    val eraYear = eraYearPattern.matchEntire(text)
    val name = eraYear?.groupValues?.get(1) ?: text
    val year = eraYear?.groupValues?.get(2)?.toInt()
    val found = if (readingPattern.matches(name)) {
        findByReading(eras, name, wholeName = year != null)
    } else {
        // 「天平5」で天平勝宝なども出ないように，年があれば名前が完全に一致するものを優先する
        val exact = if (year == null) emptyList() else eras.filter { it.name == name }
        exact.ifEmpty { eras.filter { name in it.name } }.asReversed()
    }
    return if (year == null) {
        found.map { HistoricalEraMatch(it, null) }
    } else {
        found.filter { it.hasYear(year) }.map { HistoricalEraMatch(it, year) }
    }
}
