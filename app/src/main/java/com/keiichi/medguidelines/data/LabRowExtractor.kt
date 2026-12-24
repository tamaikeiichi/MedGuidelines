package com.keiichi.medguidelines.data

import java.text.Normalizer
import kotlin.math.cos
import kotlin.math.sin

/** 画像上の矩形（ピクセル） */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2
    fun union(other: Box) = Box(
        minOf(left, other.left), minOf(top, other.top),
        maxOf(right, other.right), maxOf(bottom, other.bottom)
    )
}

/** OCR が返した語（ML Kit の Element）とその位置 */
data class OcrWord(val text: String, val box: Box)

/** 表の 1 行（左から右に並べた語） */
data class OcrRow(val words: List<OcrWord>, val box: Box = words.map { it.box }.reduce(Box::union)) {
    val text: String = words.joinToString(" ") { it.text }
}

/**
 * 同じ写真を何通りかに読んだ結果（[readings]。読めなかったものは null）を、用紙の 1 行ごとに合わせたもの。
 * [slope] はその行の傾き（右に 1 進むと下に進む量）。
 */
class MergedRow(val readings: List<OcrRow?>, val slope: Float = 0f) {
    val box: Box = readings.filterNotNull().map { it.box }.reduce(Box::union)

    /** 表示や切り出しの候補選びに使う読み。項目名（[specs]）が読めているものを優先し、次に長いもの */
    fun best(specs: List<LabItemSpec>): OcrRow {
        val row = readings.filterNotNull().maxWith(
            compareBy<OcrRow> { r ->
                val text = LabRowExtractor.normalize(r.text)
                specs.count { it.looseLabel.containsMatchIn(text) }
            }.thenBy { it.text.length }
        )
        return row.copy(box = box)
    }
}

/**
 * 行から読み取った 1 項目。
 * [value] は画面で使う単位にそろえた値、[printed] と [unit] は用紙に印刷されていたまま。
 */
data class FoundValue(
    val value: Double,
    val printed: Double,
    val unit: String?,
    /** 値を読んだ行（表示用） */
    val label: String,
    /** 写真の上での行の位置 */
    val box: Box,
    /** 同じ行に印刷されていた基準範囲の上限（LDH の「基準値上限 × 2」に使う）。単位は印刷のまま */
    val upperLimit: Double? = null,
    /** 静脈血と書かれた用紙の値（pO₂ を PaO₂ の代わりにはできないので、画面で知らせる） */
    val venous: Boolean = false,
    /** 小数点が読めていたか（「38」は「3.8」の小数点が落ちたものかもしれない） */
    val hasDecimalPoint: Boolean = true,
    /** 1 通りの読みでしか読めなかった（手書きの項目だけ）。画面で確認を促す */
    val uncertain: Boolean = false,
)

/**
 * OCR の結果から、決まり（[LabItemSpec]）に従って検査値を取り出す。
 * AI を使わないので速く（1 秒前後）、どの行から読んだかを必ず示せる。
 */
object LabRowExtractor {

    /**
     * 語を表の行にまとめる。写真の傾き（[angleDegrees]、ML Kit の行の角度の中央値）を打ち消してから、
     * 縦の位置が近い語を同じ行とみなす。
     */
    fun groupRows(words: List<OcrWord>, angleDegrees: Float = 0f): List<OcrRow> {
        val a = Math.toRadians(-angleDegrees.toDouble())
        fun projectedY(w: OcrWord) = (w.box.centerX * sin(a) + w.box.centerY * cos(a)).toFloat()

        val rows = mutableListOf<MutableList<OcrWord>>()
        val rowY = mutableListOf<Float>()
        for (word in words.filter { it.text.isNotBlank() }.sortedBy(::projectedY)) {
            val y = projectedY(word)
            val index = rowY.indices.lastOrNull { i ->
                val tolerance = 0.5f * minOf(word.box.height, rows[i].minOf { it.box.height })
                kotlin.math.abs(rowY[i] - y) <= tolerance
            }
            if (index == null) {
                rows += mutableListOf(word)
                rowY += y
            } else {
                rows[index] += word
                rowY[index] = rows[index].map(::projectedY).average().toFloat()
            }
        }
        return rows.map { row -> OcrRow(row.sortedBy { it.box.left }) }
    }

    /**
     * 何通りかに読んだ語（[readings]）を、まとめて用紙の行に分ける。
     *
     * 画面や用紙を斜めから撮ると、行の傾きは上と下で違う（実際の写真で、上の行は右上がり、下の行は右下がりだった）。
     * そこで、傾きが縦の位置に比例して変わるとみなし、語が最もはっきり行に分かれる傾きを探す。
     *
     * [handwritten]: 手書きの大きな字は印刷の行から上下にずれるので、大きな字ほどゆるく同じ行とみなす。
     */
    fun mergeReadings(
        readings: List<List<OcrWord>>, angleDegrees: Float = 0f, handwritten: Boolean = false,
    ): List<MergedRow> {
        val words = readings.flatMapIndexed { i, list -> list.filter { it.text.isNotBlank() }.map { i to it } }
        if (words.isEmpty()) return emptyList()
        val all = words.map { it.second }
        val textHeight = all.map { it.box.height }.sorted()[all.size / 2].coerceAtLeast(1f)
        val skew = fitSkew(all, kotlin.math.tan(Math.toRadians(angleDegrees.toDouble())).toFloat(), textHeight)

        class Cluster(val members: MutableList<Pair<Int, OcrWord>>, var y: Float)
        val clusters = mutableListOf<Cluster>()
        for (w in words.sortedBy { skew.rowY(it.second.box) }) {
            val y = skew.rowY(w.second.box)
            val last = clusters.lastOrNull()
            val height = if (!handwritten || last == null) textHeight else
                maxOf(textHeight, w.second.box.height, last.members.maxOf { it.second.box.height }).coerceAtMost(3 * textHeight)
            if (last != null && y - last.y <= (if (handwritten) 0.6f else 0.45f) * height) {
                last.members += w
                last.y += (y - last.y) / last.members.size
            } else {
                clusters += Cluster(mutableListOf(w), y)
            }
        }
        return clusters.map { c ->
            MergedRow(
                readings.indices.map { i ->
                    c.members.filter { it.first == i }.map { it.second }.sortedBy { it.box.left }
                        .takeIf { it.isNotEmpty() }?.let { OcrRow(it) }
                },
                skew.slopeAt(c.y),
            )
        }
    }

    /** 行の傾き。左右の中央（[x0]）で高さ y0 を通る行の傾きは a + b * (y0 - [yMid]) */
    private class Skew(val a: Float, val b: Float, val x0: Float, val yMid: Float) {
        fun slopeAt(y0: Float) = a + b * (y0 - yMid)
        /** この位置を通る行の、左右の中央での高さ */
        fun rowY(box: Box): Float {
            val dx = box.centerX - x0
            return yMid + (box.centerY - yMid - a * dx) / (1 + b * dx)
        }
    }

    private fun fitSkew(words: List<OcrWord>, startSlope: Float, textHeight: Float): Skew {
        val left = words.minOf { it.box.left }
        val right = words.maxOf { it.box.right }
        val top = words.minOf { it.box.top }
        val bottom = words.maxOf { it.box.bottom }
        val x0 = (left + right) / 2
        val yMid = (top + bottom) / 2
        val halfHeight = ((bottom - top) / 2).coerceAtLeast(1f)
        val bin = textHeight / 5
        val histogram = FloatArray(((bottom - top) * 1.5f / bin).toInt() + 40)
        val origin = top - (bottom - top) * 0.25f - 20 * bin

        // 同じ高さに集まるほど高い点になる
        fun score(skew: Skew): Float {
            histogram.fill(0f)
            for (w in words) {
                val p = (skew.rowY(w.box) - origin) / bin
                val i = p.toInt()
                if (i < 0 || i + 1 >= histogram.size) continue
                histogram[i] += 1 - (p - i)
                histogram[i + 1] += p - i
            }
            return histogram.fold(0f) { sum, v -> sum + v * v }
        }

        // 差が小さいときは、傾きの少ないほうを選ぶ
        var best = Skew(startSlope, 0f, x0, yMid)
        var bestScore = score(best) * 1.02f
        for (i in -24..24) for (j in -12..12) {
            val skew = Skew(startSlope + i * 0.0025f, j * 0.005f / halfHeight, x0, yMid)
            val s = score(skew)
            if (s > bestScore) {
                best = skew
                bestScore = s
            }
        }
        return best
    }

    private val number = Regex("""(?<![\d.])(\d+(?:\.\d+)?)(?![\d.])""")
    private val rangeAfter = Regex("""^\s*[-~〜]\s*\d""")
    // 負の値がありうる項目では「-5.0 -2~2」の「 -2」を範囲とみなさない（空白のあとに付いた「-」は符号）
    private val rangeAfterSigned = Regex("""^(?:\s*[~〜]|-|\s+-\s)\s*[-+]?\d""")
    // 日本語の OCR は「-2.7」の「-」を漢字の「一」や長音の「ー」と読む（実際の写真で BE -2.7 が +2.7 になった）
    private val minusBefore = Regex("""[-−–—―‐一ー]\s*$""")
    // 「0.07」の小数点が消えて「0 07 mg/dL」になったもの。値が分からないので読まない
    private val brokenDecimalAfter = Regex("""^\s+\d{1,2}\s*(?:m?g|mm|U|%)""", RegexOption.IGNORE_CASE)
    /** 基準範囲（「124-222」「-2.0~+2.0」） */
    private val range = Regex("""(?<![\d.])([-−–+]?\d+(?:\.\d+)?)\s*[-~〜]\s*\+?(\d+(?:\.\d+)?)(?![\d.])""")
    // 「-」の前に数字があるときだけ範囲とみなす（「Cl- 101」の「-」はイオンの記号）
    private val rangeBefore = Regex("""\d\s*[-~〜]\s*$""")

    // 数値の後ろの H / L などの印は飛ばし、知っている単位だけを取る
    private val unitAfter = Regex(
        // OCR は「mmol/ L」「mmol / L」のように空白を入れたり、「mmal/L」と読んだりすることがある
        """^\s*(?:[HLhl*↑↓]\s*)?((?:mg|g|[uµμ]mol|mm[oa0]l|meq)\s*/\s*(?:dl|l)\b|mmhg\b|kpa\b|torr\b|%|cm\b|kg\b(?!\s*/)|lbs?\b)""",
        RegexOption.IGNORE_CASE
    )

    /** 行のリストから各項目を探す。見つからない項目はキーごと入らない。同じキーの決まりは上から順に試す。 */
    fun extract(rows: List<OcrRow>, specs: List<LabItemSpec>): Map<String, FoundValue> =
        extractMerged(rows.map { MergedRow(listOf(it)) }, specs)

    // 「ジョウミャクケツ サンプル」。動脈血は「ドウミャクケツ」なので「ョ」まで見る
    private val venousSample = Regex("""([ョヨ]ウミャ|静脈血|\bVENOUS\b)""", RegexOption.IGNORE_CASE)

    /** 静脈血と書かれた用紙か */
    fun isVenous(rows: List<MergedRow>): Boolean =
        rows.any { row -> row.readings.any { it != null && venousSample.containsMatchIn(normalize(it.text)) } }

    /** 何通りかの読みを合わせた行から各項目を探す。値は読みの多数決で決める。 */
    fun extractMerged(rows: List<MergedRow>, specs: List<LabItemSpec>): Map<String, FoundValue> {
        val plainTexts = rows.map { row -> row.readings.map { r -> r?.let { normalize(it.text) } } }
        val venous = isVenous(rows)
        val found = linkedMapOf<String, FoundValue>()
        for (spec in specs) {
            if (spec.key in found) continue
            val texts = if (spec.prepare == null) plainTexts else plainTexts.map { row -> row.map { it?.let(spec.prepare) } }
            if (spec.notOnSheetWith != null && plainTexts.any { t -> t.any { it != null && spec.notOnSheetWith.containsMatchIn(it) } }) continue
            for ((row, rowTexts) in rows.zip(texts)) {
                val value = vote(candidates(row, joinBrokenDecimals(rowTexts, spec), spec), spec) ?: continue
                found[spec.key] = value.copy(box = row.box, venous = venous)
                break
            }
            if (spec.handwritten && spec.key !in found) underHeader(rows, spec)?.let { found[spec.key] = it }
        }
        return found
    }

    private val onlyValue = Regex("""^[^\p{L}\d]*\d+(?:\.\d+)?\s*(?:cm|m|kg)?[^\p{L}\d]*$""", RegexOption.IGNORE_CASE)

    /**
     * 項目名の下に値がある表（「身長 体重 BMI」の行の下に「165.2 60.3 22.1」）。
     * 見出しの行に数字が無く、ほかの見出し（[LabItemSpec.stopAt]）も並んでいるときだけ使う。
     */
    private fun underHeader(rows: List<MergedRow>, spec: LabItemSpec): FoundValue? {
        val stopAt = spec.stopAt ?: return null
        val byRow = mutableMapOf<MergedRow, MutableList<FoundValue>>()
        for ((h, header) in rows.withIndex()) {
            // 英語の OCR は日本語の見出しを読めないので、見出しは読めた読みのものをどの読みにも使う
            val words = header.readings.filterNotNull().firstOrNull { r ->
                val text = normalize(r.text)
                text.none { it.isDigit() } && labelIn(text, spec) != null && stopAt.containsMatchIn(text)
            }?.words ?: continue
            val label = words.singleOrNull { isRowOf(it.text, spec) && !stopAt.containsMatchIn(normalize(it.text)) } ?: continue
            for (row in rows.drop(h + 1).take(3)) {
                if (row.box.centerY - header.box.centerY > 6 * label.box.height) break
                for (reading in row.readings.filterNotNull()) {
                    val cell = reading.words.filter { w -> words.minBy { kotlin.math.abs(it.box.centerX - w.box.centerX) } === label }
                    if (cell.isEmpty()) continue
                    val text = normalize(cell.joinToString(" ") { it.text }).let { spec.prepare?.invoke(it) ?: it }
                    if (!onlyValue.matches(text)) continue
                    findIn("${normalize(label.text)} $text", spec)?.let { byRow.getOrPut(row) { mutableListOf() } += it }
                }
                byRow[row]?.let { return vote(it, spec)?.copy(box = row.box) }
            }
        }
        return null
    }

    private val brokenDecimal = Regex("""(?<![\d.])(\d{1,3})\s(\d{1,2})(?=\s*m?(?:n?g|mol)\b)""", RegexOption.IGNORE_CASE)

    /**
     * 小数点が消えて「1 28 mg/dL」と「128 mg/dL」に読みが分かれたものを「1.28」に戻す。
     * くっついた読みがあるので、2 つの列の数値ではない。
     * 「128」がその項目でありうる値のとき（BUN など）は、字の間が空いただけかもしれないので直さない。
     */
    private fun joinBrokenDecimals(texts: List<String?>, spec: LabItemSpec): List<String?> {
        if (texts.size < 2) return texts
        return texts.map { text ->
            text?.replace(brokenDecimal) { m ->
                val (whole, fraction) = m.destructured
                val joined = whole + fraction
                val glued = Regex("""(?<![\d.])$joined(?![\d.])""")
                if (joined.toDouble() !in spec.plausible && texts.any { it != null && glued.containsMatchIn(it) }) "$whole.$fraction"
                else m.value
            }
        }
    }

    /** 1 つの行から、読みごとの値を集める */
    private fun candidates(row: MergedRow, texts: List<String?>, spec: LabItemSpec): List<FoundValue> {
        val labels = texts.map { t -> t?.let { labelIn(it, spec) } }
        val donor = labels.indexOfFirst { it != null }
        if (donor < 0) return emptyList()
        // 項目名が行の先頭にあるときは、ほかの読みの項目名も見る。
        // 1 つの読みが「pCO₂」の C を落として「pO₂」に見えても、ほかの読みで pCO₂ と分かれば使わない
        if (spec.exclude != null && labels.filterNotNull().all { it.segmentStart == 0 }) {
            val excluded = texts.any { t ->
                val end = t?.let { number.find(it) }?.range?.first ?: return@any false
                spec.exclude.containsMatchIn(t.substring(0, end))
            }
            if (excluded) return emptyList()
        }
        val labelWord = labelWord(row.readings[donor]!!, spec)
        // 2 段組みの用紙では項目名が行の途中にもある。同じ場所をほかの読みがどう読んだかを見る
        // （英語の OCR は「随時尿CRE」の「尿」を落として「CRE」だけにする）
        if (spec.exclude != null && labelWord != null) {
            val excluded = row.readings.any { r ->
                val same = r?.words.orEmpty().filter { it.box.left < labelWord.box.right && it.box.right > labelWord.box.left }
                val text = normalize(same.joinToString(" ") { it.text })
                spec.exclude.containsMatchIn(text.substring(0, number.find(text)?.range?.first ?: text.length))
            }
            if (excluded) return emptyList()
        }
        val labelRight = labelWord?.takeIf { !number.containsMatchIn(normalize(it.text).substringAfterLabel(spec)) }?.box?.right
        return texts.mapIndexedNotNull { i, text ->
            when {
                text == null -> null
                labels[i] != null -> findIn(text, spec)
                // この読みは項目名を落とした（英語の OCR は「クレアチニン」を読めない）。
                // ほかの読みで分かった項目名の、右にある語だけを使う
                labelRight == null -> null
                else -> {
                    val end = stopLeft(row.readings[donor]!!, labelRight, spec)
                    val rest = row.readings[i]!!.words.filter { it.box.centerX > labelRight && it.box.centerX < end }
                    val name = labels[donor]!!.name
                    if (rest.isEmpty()) null else findIn(
                        "$name " + normalize(rest.joinToString(" ") { it.text }).let { spec.prepare?.invoke(it) ?: it }, spec
                    )
                }
            }
        }
    }

    /** 項目名より右で、次の項目（[LabItemSpec.stopAt]）が始まる位置 */
    private fun stopLeft(row: OcrRow, labelRight: Float, spec: LabItemSpec): Float {
        val stopAt = spec.stopAt ?: return Float.MAX_VALUE
        val right = row.words.filter { it.box.centerX > labelRight }
        val n = (1..right.size).firstOrNull { n -> stopAt.containsMatchIn(normalize(right.take(n).joinToString(" ") { it.text })) }
        return n?.let { right[it - 1].box.left } ?: Float.MAX_VALUE
    }

    /** 項目名（の終わり）が入っている語 */
    internal fun labelWord(row: OcrRow, spec: LabItemSpec): OcrWord? =
        (1..row.words.size)
            .firstOrNull { n -> labelIn(normalize(row.words.take(n).joinToString(" ") { it.text }), spec) != null }
            ?.let { row.words[it - 1] }

    /** 項目名の後ろの部分。項目名と値が 1 語につながっている（「UN8.5」）かを見るのに使う */
    private fun String.substringAfterLabel(spec: LabItemSpec): String =
        spec.label.findAll(this).lastOrNull()?.let { substring(it.range.last + 1) } ?: ""

    /**
     * 読みごとの値から 1 つに決める。OCR は小数点や「-」を落とすことはあっても、無いものを足すことはほとんどない。
     * そのため「73」は「7.3」に、「4.1」は「-4.1」に（符号のある項目だけ）賛成したものとして数える。
     * 同数で割れたときは、間違えるよりは読まない。
     */
    private fun vote(candidates: List<FoundValue>, spec: LabItemSpec): FoundValue? {
        if (candidates.isEmpty()) return null
        val groups = candidates.groupBy { it.printed }
        val votes = groups.keys.associateWith { groups.getValue(it).size }.toMutableMap()
        for (weak in groups.keys) {
            val strong = groups.keys
                .filter { it != weak && lostMark(weak = weak, strong = it, signed = spec.signed) }
                .maxByOrNull { groups.getValue(it).size } ?: continue
            votes[strong] = votes.getValue(strong) + groups.getValue(weak).size
            votes[weak] = 0
        }
        val top = votes.values.max()
        val winner = votes.filterValues { it == top }.keys.singleOrNull() ?: return null
        val group = groups.getValue(winner)
        // 手書きは読みが割れやすい。過半数がそろわなければ読まない
        if (spec.handwritten && top * 2 <= candidates.size) return null
        if (spec.alwaysDecimal && group.none { it.hasDecimalPoint }) return null
        // 単位や基準範囲は、読めたもののうち最も多いもの
        return group.first().copy(
            unit = mostCommon(group.map { it.unit }),
            upperLimit = mostCommon(group.map { it.upperLimit }) ?: mostCommon(candidates.map { it.upperLimit }),
            uncertain = spec.handwritten && top == 1,
        )
    }

    private fun <T : Any> mostCommon(values: List<T?>): T? =
        values.filterNotNull().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    /** [weak] は、[strong] から小数点や「-」が落ちたものとみなせるか（「73」と「7.3」、「4.1」と「-4.1」） */
    fun lostMark(weak: Double, strong: Double, signed: Boolean): Boolean {
        if (weak < 0 && strong > 0) return false
        if (strong < 0 && !signed) return false
        val a = kotlin.math.abs(weak)
        val b = kotlin.math.abs(strong)
        if (a == b) return weak > 0 && strong < 0
        // 小数点が落ちた読みは必ず整数
        if (a != kotlin.math.floor(a)) return false
        return listOf(10.0, 100.0, 1000.0).any { kotlin.math.abs(b * it - a) < 1e-6 * maxOf(1.0, a) }
    }

    /** 2 段組みの右の段によく並ぶ項目。項目名と値の間にこれがあれば、値はその項目のもの */
    private val otherItem = Regex(
        """(GFR|FIB-?4|尿(?!素窒素)|LDL|HDL|コレステ|中性脂肪|総蛋白|アルブミン|A/G|乳ビ|溶血|アミラーゼ|リパーゼ|HBs|HCV|HbA1c|血糖|\bAFP\b|\bCEA\b|\bCA19)""",
        RegexOption.IGNORE_CASE
    )

    private class Label(val name: String, val segmentStart: Int)

    private fun labelIn(text: String, spec: LabItemSpec): Label? {
        for (m in spec.label.findAll(text)) {
            val (start, end) = segment(text, m.range)
            if (spec.exclude?.containsMatchIn(text.substring(start, end)) == true) continue
            return Label(m.value.trim(), start)
        }
        return null
    }

    /** 項目名のまわり: 前の数値の後ろから次の数値の手前まで */
    private fun segment(text: String, label: IntRange): Pair<Int, Int> {
        val start = number.findAll(text).lastOrNull { it.range.last < label.first }?.range?.last?.plus(1) ?: 0
        val end = number.find(text, label.last + 1)?.range?.first ?: text.length
        return start to end
    }

    /** この行が [spec] の項目とみなせるか（項目名が読めていて、除外する語が無い） */
    fun isRowOf(rowText: String, spec: LabItemSpec): Boolean = labelIn(normalize(rowText), spec) != null

    private fun findIn(row: String, spec: LabItemSpec): FoundValue? {
        // 読み飛ばす部分は同じ長さの空白にして、位置をずらさない
        val skipped = spec.skip?.find(row)?.value?.replace(" ", "")
        val text = spec.skip?.replace(row) { " ".repeat(it.value.length) } ?: row
        for (m in spec.label.findAll(text)) {
            // 除外語は、この項目のラベル部分だけで探す
            val (segmentStart, segmentEnd) = segment(text, m.range)
            if (spec.exclude?.containsMatchIn(text.substring(segmentStart, segmentEnd)) == true) continue
            val (printed, unitAfterValue, end) = firstValue(text, m.range.last + 1, spec.signed) ?: continue
            if (brokenDecimalAfter.containsMatchIn(text.substring(end))) continue
            // 結果が空欄で、右の段の別の項目の値まで進んでしまった
            if (otherItem.containsMatchIn(text.substring(m.range.last + 1, end).replace(spec.label, " "))) continue
            if (spec.stopAt?.containsMatchIn(text.substring(m.range.last + 1, end)) == true) continue
            // 手書きで読めなかった数字（?）を飛ばして、その先の数値を拾わない
            if (spec.handwritten && '?' in text.substring(m.range.last + 1, end)) continue
            val unit = unitAfterValue ?: skipped
            if (spec.requireUnit && unit == null) continue
            if (spec.unitPattern != null && unit != null && !spec.unitPattern.containsMatchIn(unit)) continue
            val value = spec.toStandard(printed, unit)
            if (value !in spec.plausible) continue
            return FoundValue(
                value, printed, unit, text.substring(segmentStart, segmentEnd).trim(), Box(0f, 0f, 0f, 0f),
                upperLimit = upperLimitIn(text.substring(end)),
                hasDecimalPoint = text.substring(0, end).takeLastWhile { it.isDigit() || it == '.' }.contains('.'),
            )
        }
        return null
    }

    /** [from] より右で最初の、基準値の範囲（「0.4-1.5」）ではない数値と、その直後の単位と、読み終えた位置 */
    private fun firstValue(text: String, from: Int, signed: Boolean): Triple<Double, String?, Int>? {
        val rangeAfter = if (signed) rangeAfterSigned else rangeAfter
        for (m in number.findAll(text, from)) {
            if (rangeAfter.containsMatchIn(text.substring(m.range.last + 1))) continue
            if (rangeBefore.containsMatchIn(text.substring(0, m.range.first))) continue
            val negative = signed && minusBefore.containsMatchIn(text.substring(from, m.range.first))
            val unit = unitAfter.find(text.substring(m.range.last + 1))?.groupValues?.get(1)?.replace(" ", "")
            val value = m.value.toDouble()
            return Triple(if (negative) -value else value, unit, m.range.last + 1)
        }
        return null
    }

    /** 値の右に書かれた基準範囲の上限 */
    private fun upperLimitIn(rest: String): Double? = range.findAll(rest).firstNotNullOfOrNull { m ->
        val lower = m.groupValues[1].replace(Regex("[−–]"), "-").toDoubleOrNull() ?: return@firstNotNullOfOrNull null
        val upper = m.groupValues[2].toDouble()
        upper.takeIf { it > lower }
    }

    // OCR が小数点の前後で語を切ることがある（実物の写真で「0.60」→「0. 60」）
    private val splitDecimal = Regex("""(\d)\s*\.\s*(\d)""")

    /** 全角の数字・記号を半角にそろえ（「２．６」「％」「／」、「CO₂」の ₂ など）、切れた小数をつなぐ */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).replace(splitDecimal, "$1.$2")
}
