package com.keiichi.medguidelines.data

/** 写真から読める予後因子（画面の並びと同じ順。SIRS と年齢は読めない） */
enum class PancreatitisLabFactor(val keys: List<String>) {
    BASE_EXCESS(listOf("BE")),
    PAO2(listOf("PO2")),
    BUN_CR(listOf("BUN", "CRE")),
    LDH(listOf("LDH")),
    PLATELET(listOf("PLT")),
    CALCIUM(listOf("CA")),
    CRP(listOf("CRP")),
}

/**
 * 写真から読み取った値（[LabItemSpecs.ACUTE_PANCREATITIS] のキー）を、急性膵炎の予後因子（厚生労働省 2008）にする。
 * 生化学と血液ガスは別の用紙のことが多いので、何回かに分けて読んだ値を合わせて使う。
 */
object AcutePancreatitisLabExtraction {
    /** 用紙に基準範囲が無いときの LDH の基準値上限（日本の共用基準範囲、IFCC 法 124–222 U/L） */
    const val DEFAULT_LDH_UPPER_LIMIT = 222.0

    /** 今までに読んだ値に、新しく読んだ値を足す（同じ項目は新しいほうにする） */
    fun merge(old: Map<String, FoundValue>, new: Map<String, FoundValue>): Map<String, FoundValue> = old + new

    fun ldhUpperLimit(values: Map<String, FoundValue>): Double =
        values["LDH"]?.upperLimit ?: DEFAULT_LDH_UPPER_LIMIT

    /** 値から当てはまるかを決める。必要な値が 1 つも読めていない因子は null */
    fun meets(factor: PancreatitisLabFactor, values: Map<String, FoundValue>): Boolean? {
        fun v(key: String) = values[key]?.value
        return when (factor) {
            PancreatitisLabFactor.BASE_EXCESS -> v("BE")?.let { it <= -3.0 }
            PancreatitisLabFactor.PAO2 -> v("PO2")?.let { it <= 60.0 }
            PancreatitisLabFactor.BUN_CR -> {
                val bun = v("BUN")
                val cr = v("CRE")
                if (bun == null && cr == null) null
                else (bun != null && bun >= 40.0) || (cr != null && cr >= 2.0)
            }
            PancreatitisLabFactor.LDH -> v("LDH")?.let { it >= 2 * ldhUpperLimit(values) }
            PancreatitisLabFactor.PLATELET -> v("PLT")?.let { it <= 10.0 } // 10 万/µL
            PancreatitisLabFactor.CALCIUM -> v("CA")?.let { it <= 7.5 }
            PancreatitisLabFactor.CRP -> v("CRP")?.let { it >= 15.0 }
        }
    }

    /**
     * 新しく読んだ項目（[newKeys]）に関係する因子だけ、あり／なしを決め直す。
     * 前の用紙で決めた因子や、自分で選んだ因子（ショックなど）には触れない。
     */
    fun update(values: Map<String, FoundValue>, newKeys: Set<String>): Map<PancreatitisLabFactor, Boolean> =
        PancreatitisLabFactor.entries
            .filter { f -> f.keys.any { it in newKeys } }
            .mapNotNull { f -> meets(f, values)?.let { f to it } }
            .toMap()
}
