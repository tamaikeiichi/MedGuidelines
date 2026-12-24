package com.keiichi.medguidelines.data

/**
 * 身長・体重の写真（印刷した用紙に手書きで記入したもの、メモの「165cm 60kg」など）を読む決まり。
 *
 * 手書きの数字は OCR が英字と読み違えたり、間を空けて読んだりする。[prepare] で直せるものだけを直し、
 * どちらとも取れるもの（「60 5 kg」は 60.5 か、60 と別の 5 か）は読まない。
 */
object BodySizeSpecs {
    const val HEIGHT = "HEIGHT"
    const val WEIGHT = "WEIGHT"

    private fun r(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    // 手書きの「長」「体」は、形の似た字に読まれることがある
    private const val HEIGHT_JA = """身\s*[長表]"""
    private const val WEIGHT_JA = """[体休]\s*重"""
    private const val HEIGHT_EN = """(?<![A-Za-z])(?:HEIGHT|Ht|B\.?H|H(?=\s*[:=;]?\s*1\d\d))(?![A-Za-z])"""
    private const val WEIGHT_EN = """(?<![A-Za-z])(?:WEIGHT|Wt|B\.?W|W(?=\s*[:=;]?\s*\d\d))(?![A-Za-z])"""

    private val otherHeight = r("""(座高|歳時|歳の|出生|低下|縮|前回|SITTING|BIRTH)""")
    private val otherWeight = r(
        """(標準|理想|目標|適正|増|減|変化|出生|歳時|歳の|前回|以前|通常|平常|ドライ|乾燥|妊娠前|除脂肪|補正|調整|IDEAL|STANDARD|TARGET|LOSS|GAIN|BIRTH|DRY|LEAN|USUAL|ADJ)"""
    )

    private const val HEIGHT_DESCRIPTION =
        "body height (身長, Height, Ht, BH), usually in cm. NOT waist (腹囲), NOT sitting height (座高)"
    private const val WEIGHT_DESCRIPTION =
        "current body weight (体重, Weight, Wt, BW), usually in kg. NOT ideal/standard weight (標準体重), NOT BMI, NOT a weight change"

    private fun height(label: Regex, prepare: (String) -> String) = LabItemSpec(
        key = HEIGHT,
        description = HEIGHT_DESCRIPTION,
        label = label,
        exclude = otherHeight,
        looseLabel = r("""($HEIGHT_JA|$HEIGHT_EN|\d\s*c[mn](?![A-Za-z]))"""),
        unitPattern = r("""^(cm|m)$"""),
        // OCR は手書きの先頭の「1」をよく落とす（147 → 47）。成人の指標なので、100 cm 未満は読まない
        plausible = 100.0..230.0,
        toStandard = { v, unit ->
            when {
                // 「1.65 m」。「1」や「2」だけなら、残りの数字が読めていない
                v < 3 && !unit.equals("cm", ignoreCase = true) -> if (v % 1.0 == 0.0) Double.NaN else v * 100
                else -> v
            }
        },
        handwritten = true,
        prepare = prepare,
        stopAt = r("""($WEIGHT_JA|$WEIGHT_EN|BMI|腹囲|胸囲|頭囲|血圧|体温|年齢|体脂肪)"""),
    )

    private fun weight(label: Regex, prepare: (String) -> String) = LabItemSpec(
        key = WEIGHT,
        description = WEIGHT_DESCRIPTION,
        label = label,
        exclude = otherWeight,
        looseLabel = r("""($WEIGHT_JA|$WEIGHT_EN|\d\s*k[gq](?![A-Za-z]))"""),
        unitPattern = r("""^(kg|lbs?)$"""),
        plausible = 10.0..300.0,
        toStandard = { v, unit ->
            when {
                unit?.startsWith("lb", ignoreCase = true) == true -> v * 0.45359237
                else -> v
            }
        },
        handwritten = true,
        prepare = prepare,
        stopAt = r("""($HEIGHT_JA|$HEIGHT_EN|BMI|腹囲|胸囲|頭囲|血圧|体温|年齢|体脂肪)"""),
    )

    /** 上から順に試す: 日本語の項目名、英語の項目名、項目名なし */
    val ALL = listOf(
        height(r(HEIGHT_JA)) { prepareHeight(it) },
        height(r(HEIGHT_EN)) { prepareHeight(it) },
        height(r(HEIGHT_JA)) { labelBareHeight(prepareHeight(it)) },
        weight(r(WEIGHT_JA)) { prepareWeight(it) },
        weight(r(WEIGHT_EN)) { prepareWeight(it) },
        weight(r(WEIGHT_JA)) { labelBareWeight(prepareWeight(it)) },
    )

    // --- 手書きの読み違いを直す ---

    private val cm = Regex("""(?<=[\dOoIlSsbBZz\s(\[])[cC]\s?[mnMN](?![A-Za-z])""")
    private val kg = Regex("""(?<=[\dOoIlSsbBZz\s(\[])[kK]\s?(?:[gGqQ](?![A-Za-z])|9(?![A-Za-z0-9]))""")

    private const val DIGIT_LIKE = """0-9OoDIl!SsbBZzq〇○"""
    /** 数字と、数字に似た英字だけでできた語 */
    private val numberLike = Regex("""(?<![A-Za-z0-9.])[$DIGIT_LIKE]+(?:[.,・][$DIGIT_LIKE]{1,2})?(?=$|cm|kg|[^A-Za-z0-9.,])""")
    private val lookalikes = mapOf(
        'O' to '0', 'o' to '0', 'D' to '0', '〇' to '0', '○' to '0', 'I' to '1', 'l' to '1', '!' to '1',
        'S' to '5', 's' to '5', 'b' to '6', 'B' to '8', 'Z' to '2', 'z' to '2', 'q' to '9', ',' to '.', '・' to '.',
    )

    /** 読めなかった数字の印 */
    private const val UNREADABLE = "?"

    /** [strokeIsOne]: 数字の前の縦棒（I, l, !）を 1 とみなす。そうでなければ、枠の線かもしれないので読まない */
    private fun fixDigits(text: String, strokeIsOne: Boolean): String =
        numberLike.replace(text.replace('|', ' ').replace(cm, "cm ").replace(kg, "kg ")) { m ->
            when {
                m.value.none { it.isDigit() } -> m.value
                !strokeIsOne && m.value.first() in "Il!" -> UNREADABLE
                else -> m.value.map { lookalikes[it] ?: it }.joinToString("")
            }
        }

    /** 「身長/体重 165/60」「身長(cm) 体重(kg) 165 60」を、項目ごとに書き直す */
    private val pair = Regex(
        """$HEIGHT_JA([^\d?]{0,8})$WEIGHT_JA[^\d?]{0,10}(\d{3}(?:\.\d+)?)[^\d?.]{1,8}(\d{2,3}(?:\.\d+)?)(?![\d.])"""
    )

    private fun splitPair(text: String) = pair.replace(text) { m -> "身長 ${m.groupValues[2]} cm 体重 ${m.groupValues[3]} kg " }

    private val spacedHeight = Regex("""(?<![\d.])(\d\s?\d\s?\d)(\.\d)?(?=\s*cm)""")
    private val lostPointHeight = Regex("""(?<![\d.])\d{3}\s\d(?=\s*cm)""")

    internal fun prepareHeight(text: String): String =
        splitPair(fixDigits(text, strokeIsOne = true))
            .replace(lostPointHeight, UNREADABLE)
            .replace(spacedHeight) { it.value.replace(" ", "") }

    private val spacedWeight = Regex("""(?<![\d.])(\d) (\d(?:\.\d)?)(?![\d.])""")
    private val lostPointWeight = Regex("""(?<![\d.])\d{2,3}\s\d(?=\s*kg|\s*$)""")

    internal fun prepareWeight(text: String): String =
        splitPair(fixDigits(text, strokeIsOne = false))
            .replace(lostPointWeight, UNREADABLE)
            .replace(spacedWeight, "$1$2")

    // --- 項目名の無いメモ（「72歳男性 165cm 60kg」） ---

    private val bareHeight = Regex("""(?<![\d.?])\d{3}(?:\.\d)?\s*cm""")
    private val bareWeight = Regex("""(?<![\d.?])\d{2,3}(?:\.\d)?\s*kg(?!\s*/)""")
    /** 数値が別のものを表す行 */
    private val otherMeasure = r("""(腹囲|胸囲|頭囲|周囲|WAIST|握力|筋肉|脂肪|骨量|WBC|/\s*kg|mg)""")
    /** 身長・体重のメモに一緒に書かれる語 */
    private val expectedWords = r("""(BMI|\d+(?:\.\d+)?|cm|kg|[歳才男女性MFyo])""")

    private fun isBareNote(text: String): Boolean {
        if (otherMeasure.containsMatchIn(text)) return false
        if (bareHeight.containsMatchIn(text) && bareWeight.containsMatchIn(text)) return true
        return text.replace(expectedWords, "").count { it.isLetter() } <= 2
    }

    private fun labelBareHeight(text: String) =
        if (r(HEIGHT_JA).containsMatchIn(text) || !isBareNote(text)) text
        else bareHeight.replaceFirstIn(text) { "身長 ${it.value}" }

    private fun labelBareWeight(text: String) =
        if (r(WEIGHT_JA).containsMatchIn(text) || !isBareNote(text)) text
        else bareWeight.replaceFirstIn(text) { "体重 ${it.value}" }

    private fun Regex.replaceFirstIn(text: String, transform: (MatchResult) -> String): String =
        find(text)?.let { text.replaceRange(it.range, transform(it)) } ?: text
}
