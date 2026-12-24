package com.keiichi.medguidelines.data

/**
 * 用紙の上で、項目名の右の、値が（手書きで）書かれているはずの場所。
 * OCR が手書きの数字をまったく見つけられなくても、印刷された項目名と単位の位置から決められる。
 */
data class HandwritingRegion(
    val left: Float,
    val right: Float,
    /** 項目名の中央の高さ。右に 1 進むと [slope] だけ下がる */
    val centerX: Float,
    val centerY: Float,
    val slope: Float,
    /** 中央の線から上端・下端まで（上は負） */
    val top: Float,
    val bottom: Float,
    /** 項目名の字の高さ */
    val textHeight: Float,
    val row: MergedRow,
) {
    companion object {
        private val units = mapOf(
            BodySizeSpecs.HEIGHT to Regex("""^[(\[]?\s*[cC]\s?[mnMN][)\]]?$"""),
            BodySizeSpecs.WEIGHT to Regex("""^[(\[]?\s*[kK]\s?[gGqQ9][)\]]?$"""),
        )

        fun find(rows: List<MergedRow>, key: String, specs: List<LabItemSpec>): HandwritingRegion? =
            specs.filter { it.key == key && it.handwritten }.firstNotNullOfOrNull { spec ->
                rows.firstNotNullOfOrNull { row -> inRow(row, rows, spec) }
            }

        private fun inRow(row: MergedRow, rows: List<MergedRow>, spec: LabItemSpec): HandwritingRegion? {
            val readings = row.readings.filterNotNull()
            // 1 つの読みでも「標準体重」などと読めていれば使わない
            if (spec.exclude != null && readings.any { spec.exclude.containsMatchIn(LabRowExtractor.normalize(it.text)) }) return null
            val label = readings.firstNotNullOfOrNull { LabRowExtractor.labelWord(it, spec) } ?: return null
            if (label.text.any { it.isDigit() }) return null // 「体重60kg」が 1 語

            val height = label.box.height
            val slope = row.slope
            fun offset(box: Box) = box.centerY - (label.box.centerY + slope * (box.centerX - label.box.centerX))
            val others = rows.flatMap { it.readings }.filterNotNull().flatMap { it.words }
            val onLine = others.filter { it.box.left > label.box.right - height * 0.2f && kotlin.math.abs(offset(it.box)) < height }
                .map { LabRowExtractor.normalize(it.text) to it.box }.sortedBy { it.second.left }

            var left = label.box.right
            val unitWords = onLine.filter { units.getValue(spec.key).matches(it.first) }.map { it.second }
            // 「身長 (cm) 165」: 項目名のすぐ右の単位は、項目名の一部
            unitWords.filter { it.left - left < height * 0.8f }.maxOfOrNull { it.right }?.let { left = it }
            val unit = unitWords.firstOrNull { it.left > left + height * 0.8f }
            val stop = onLine.firstOrNull { it.second.left > left && spec.stopAt?.containsMatchIn(it.first) == true }?.second
            val end = listOfNotNull(unit?.left, stop?.left).minOrNull()
                ?: minOf(left + 10 * height, others.maxOf { it.box.right })
            left += height * 0.15f
            val right = end - height * 0.1f
            if (right - left < height * 0.5f) return null

            // 手書きは印刷より大きく、上にはみ出すことが多い。上下の行にはかからないようにする
            var top = -1.7f * height
            var bottom = 1.2f * height
            for (word in others) {
                if (word.box.right < left || word.box.left > right) continue
                val y = offset(word.box)
                if (y < -1.3f * height) top = maxOf(top, y + word.box.height / 2)
                if (y > 1.2f * height) bottom = minOf(bottom, y - word.box.height / 2)
            }
            return HandwritingRegion(
                left, right, label.box.centerX, label.box.centerY, slope,
                top.coerceAtMost(-0.6f * height), bottom.coerceAtLeast(0.6f * height), height, row,
            )
        }
    }
}

/** 同じ場所を何通りかに読んだ手書きの数字（[readings]）から、値を決める */
object HandwrittenVote {
    /** これより少ない読みしかそろわなければ使わない */
    private const val MIN_VOTES = 3
    private val number = Regex("""\d+(?:\.\d)?""")

    class Result(val value: Double, /** すべての読みが同じだった */ val unanimous: Boolean)

    fun decide(readings: List<String>, spec: LabItemSpec): Result? {
        val values = readings.map { it.trim('.') }.filter { number.matches(it) }.map { it.toDouble() }.filter { it in spec.plausible }
        val (value, votes) = values.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        if (votes < MIN_VOTES || votes * 2 <= values.size) return null
        return Result(value, unanimous = votes == readings.size)
    }

    /**
     * ふつうの OCR の値（[ocr]）と合わせる。同じなら確か。違えば手書き用の値を使い、確認を促す。
     * 手書き用で決まらなければ OCR の値を残すが、確かとはみなさない。
     */
    fun combine(ocr: FoundValue?, handwriting: Result?, region: HandwritingRegion, label: String): FoundValue? = when {
        handwriting == null -> ocr?.copy(uncertain = true)
        ocr != null && kotlin.math.abs(ocr.value - handwriting.value) < 1e-6 -> ocr.copy(uncertain = false)
        else -> FoundValue(
            handwriting.value, handwriting.value, unit = null, label = label, box = region.row.box,
            uncertain = ocr != null || !handwriting.unanimous,
        )
    }
}
