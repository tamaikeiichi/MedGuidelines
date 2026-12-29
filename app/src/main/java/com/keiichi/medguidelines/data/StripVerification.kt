package com.keiichi.medguidelines.data

/**
 * OCR で見つけた行を写真から切り出し、番号を付けて縦に並べた画像（ストリップ）を MedGemma に読ませ、
 * ルールで読んだ値を画像で確かめる。OCR の読み違い（「0.60」が「0. 60」に分かれるなど）に気づける。
 */
object StripVerification {

    /**
     * OCR が項目名を落とした行（数値と単位だけ）。実機の感熱紙で「pO₂ 88.0 mmHg」が「88.0 mmHg」になった。
     * 日付（「2026.01.15 08:00」）は当てはまらない。
     */
    private val unlabeled = Regex("""^\W*\d+(?:\.\d+)?(?:\s+\S+){0,2}\s*$""")

    /**
     * 切り出す行: 項目に関係しそうな行（D-Bil などの紛らわしい行もわざと入れる）。
     * ルールが選んだ行は必ず入れ、多すぎるときは関係しそうな行を上から [max] 行まで。
     */
    fun candidateRows(
        rows: List<OcrRow>,
        chosen: Collection<OcrRow>,
        specs: List<LabItemSpec>,
        max: Int = 14,
    ): List<OcrRow> {
        val related = rows.filter { row ->
            val text = LabRowExtractor.normalize(row.text)
            row in chosen || specs.any { it.looseLabel.containsMatchIn(text) } || unlabeled.matches(text)
        }
        // 手書きのメモは OCR が 1 字も読めない行もある。行の少ない写真なら、全部を MedGemma に見せる
        if (specs.any { it.handwritten } && rows.size <= max) return rows
        if (related.size <= max) return related
        val keep = chosen.toMutableSet()
        for (row in related) {
            if (keep.size >= max) break
            keep += row
        }
        return related.filter { it in keep }
    }

    /** 答えは 1 項目 1 行。血液ガスの 8 項目で 105 トークンだったので、余裕を見る */
    fun maxOutputTokens(specs: List<LabItemSpec>): Int = 60 + 25 * specs.distinctBy { it.key }.size

    /**
     * 答えの形（[prompt] で頼む行）。手書きだと答えの前に長い下書きを書くので、これ以外を書けないようにする。
     * 印刷だけの項目には使わない。実機で「**.*」（測定範囲外）の pCO2 に「33.5」を作って答えた。
     */
    fun answerPattern(specs: List<LabItemSpec>): String? =
        if (specs.none { it.handwritten }) null
        else specs.distinctBy { it.key }.joinToString("\\n") {
            it.key + """ \| (NA|#[0-9]{1,2}) \| (NA|-?[0-9]{1,5}(\.[0-9]{1,3})?( [A-Za-z0-9%/^]{1,12})?)"""
        }

    fun prompt(stripCount: Int, specs: List<LabItemSpec>): String {
        val items = specs.distinctBy { it.key }
        return buildString {
            appendLine("This image shows $stripCount strips numbered #1 to #$stripCount (the number is on the left). Each strip is one row cut from a lab report (may be Japanese or English).")
            if (specs.any { it.handwritten }) appendLine("The values may be handwritten. Read each digit carefully, and write NA if a digit is unclear. Do not calculate or guess.")
            appendLine("Find these items. Write NA if absent.")
            items.forEach { appendLine("${it.key} = ${it.description}") }
            appendLine("Reply with exactly these ${items.size} lines and nothing else, copying the value and unit exactly as printed in the image:")
            append(items.joinToString("\n") { "${it.key} | #<strip number> | <value> <unit>" })
        }
    }

    private val number = Regex("""(?<![\d.])\d+(?:\.\d+)?(?![\d.])""")

    /** MedGemma が答えた数値が、その行の OCR の結果（[FoundValue.label]）に書かれているか */
    fun printedInRow(value: FoundValue): Boolean =
        number.findAll(value.label).any { it.value.toDouble() == kotlin.math.abs(value.printed) }

    /**
     * ルールで見つからなかった項目を MedGemma の値で補ってよいか。
     * 数値がその行に印刷されていて、行の項目名が別の項目（「尿ALBクレアチニン換算値」など）でないこと。
     * 項目名が読めていない行（数値と単位だけ）は、画像で読んだ MedGemma を信じる。
     */
    fun canFill(value: FoundValue, specs: List<LabItemSpec>): Boolean =
        printedInRow(value) &&
            (unlabeled.matches(value.label) || specs.any { LabRowExtractor.isRowOf(value.label, it) })

    /**
     * 手書きの項目で、OCR が数字を読めなかった行の MedGemma の値を「確認が必要」として使ってよいか。
     * その行に、この項目の名前があること。
     */
    fun canSuggest(value: FoundValue, specs: List<LabItemSpec>): Boolean =
        specs.any { it.handwritten && LabRowExtractor.isRowOf(value.label, it) }

    /** MedGemma の答えを、ストリップの番号から元の行に結び付け、単位をそろえて値にする。 */
    fun interpret(modelOutput: String, stripRows: List<OcrRow>, specs: List<LabItemSpec>): Map<String, FoundValue> {
        val keys = specs.map { it.key }.distinct().joinToString("|") { Regex.escape(it) }
        val line = Regex(
            """^\W*($keys)\b\s*\|\s*(?:#|R|STRIP)?\s*(\d+|NA)\s*\|\s*(NA|[-−–+]?\s*[0-9]+(?:\.[0-9]+)?)\s*([^\s|]*)""",
            RegexOption.IGNORE_CASE
        )
        val found = linkedMapOf<String, FoundValue>()
        for (m in modelOutput.lines().mapNotNull { line.find(LabRowExtractor.normalize(it).trim()) }) {
            val key = m.groupValues[1].uppercase()
            val row = m.groupValues[2].toIntOrNull()?.let { stripRows.getOrNull(it - 1) } ?: continue
            val printed = m.groupValues[3].replace(Regex("""[−–]"""), "-").replace(" ", "").toDoubleOrNull() ?: continue
            val unit = m.groupValues[4].ifEmpty { null }
            val spec = specs.first { it.key == key }
            val value = spec.toStandard(printed, unit)
            if (value !in spec.plausible) continue
            found.putIfAbsent(key, FoundValue(value, printed, unit, LabRowExtractor.normalize(row.text), row.box))
        }
        return found
    }
}
