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
data class OcrRow(val words: List<OcrWord>) {
    val text: String = words.joinToString(" ") { it.text }
    val box: Box = words.map { it.box }.reduce(Box::union)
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

    private val number = Regex("""(?<![\d.])(\d+(?:\.\d+)?)(?![\d.])""")
    private val rangeAfter = Regex("""^\s*[-~〜]\s*\d""")
    // 負の値がありうる項目では「-5.0 -2~2」の「 -2」を範囲とみなさない（空白のあとに付いた「-」は符号）
    private val rangeAfterSigned = Regex("""^(?:\s*[~〜]|-|\s+-\s)\s*[-+]?\d""")
    private val minusBefore = Regex("""[-−–]\s*$""")
    /** 基準範囲（「124-222」「-2.0~+2.0」） */
    private val range = Regex("""(?<![\d.])([-−–+]?\d+(?:\.\d+)?)\s*[-~〜]\s*\+?(\d+(?:\.\d+)?)(?![\d.])""")
    // 「-」の前に数字があるときだけ範囲とみなす（「Cl- 101」の「-」はイオンの記号）
    private val rangeBefore = Regex("""\d\s*[-~〜]\s*$""")

    // 数値の後ろの H / L などの印は飛ばし、知っている単位だけを取る
    private val unitAfter = Regex(
        // OCR は「mmol/ L」「mmol / L」のように空白を入れたり、「mmal/L」と読んだりすることがある
        """^\s*(?:[HLhl*↑↓]\s*)?((?:mg|g|[uµμ]mol|mm[oa0]l|meq)\s*/\s*(?:dl|l)\b|mmhg\b|kpa\b|torr\b|%)""",
        RegexOption.IGNORE_CASE
    )

    /** 行のリストから各項目を探す。見つからない項目はキーごと入らない。同じキーの決まりは上から順に試す。 */
    fun extract(rows: List<OcrRow>, specs: List<LabItemSpec>): Map<String, FoundValue> {
        val found = linkedMapOf<String, FoundValue>()
        for (spec in specs) {
            if (spec.key in found) continue
            for (row in rows) {
                val value = findIn(normalize(row.text), spec) ?: continue
                found[spec.key] = value.copy(box = row.box)
                break
            }
        }
        return found
    }

    private fun findIn(row: String, spec: LabItemSpec): FoundValue? {
        // 読み飛ばす部分は同じ長さの空白にして、位置をずらさない
        val skipped = spec.skip?.find(row)?.value?.replace(" ", "")
        val text = spec.skip?.replace(row) { " ".repeat(it.value.length) } ?: row
        for (m in spec.label.findAll(text)) {
            // 除外語は「前の数値の後ろから次の数値の手前まで」（＝この項目のラベル部分）で探す
            val segmentStart = number.findAll(text).lastOrNull { it.range.last < m.range.first }?.range?.last?.plus(1) ?: 0
            val segmentEnd = number.find(text, m.range.last + 1)?.range?.first ?: text.length
            if (spec.exclude?.containsMatchIn(text.substring(segmentStart, segmentEnd)) == true) continue
            val (printed, unitAfterValue, end) = firstValue(text, m.range.last + 1, spec.signed) ?: continue
            val unit = unitAfterValue ?: skipped
            if (spec.requireUnit && unit == null) continue
            if (spec.unitPattern != null && unit != null && !spec.unitPattern.containsMatchIn(unit)) continue
            val value = spec.toStandard(printed, unit)
            if (value !in spec.plausible) continue
            return FoundValue(
                value, printed, unit, text.substring(segmentStart, segmentEnd).trim(), Box(0f, 0f, 0f, 0f),
                upperLimit = upperLimitIn(text.substring(end)),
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
