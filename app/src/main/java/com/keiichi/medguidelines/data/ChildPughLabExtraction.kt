package com.keiichi.medguidelines.data

/** 各項目のラジオボタンの位置（0, 1, 2 = 1点, 2点, 3点）。決められないときは null。 */
data class ChildPughLabGrades(
    val bilirubin: Int?,
    val albumin: Int?,
    val pt: Int?,
)

/** 写真から読み取った値（[LabItemSpecs.CHILD_PUGH] のキー）を、Child-Pugh の区分にする。 */
object ChildPughLabExtraction {

    /** 既存の画面と同じ区切りで、各項目のラジオボタンの位置を決める。 */
    fun grade(values: Map<String, Double>): ChildPughLabGrades = ChildPughLabGrades(
        bilirubin = values["TBIL"]?.let {
            when {
                it < 2.0 -> 0
                it <= 3.0 -> 1
                else -> 2
            }
        },
        albumin = values["ALB"]?.let {
            when {
                it > 3.5 -> 0
                it >= 2.8 -> 1
                else -> 2
            }
        },
        // INR があれば INR、無ければ PT 活性 (%) で決める
        pt = values["INR"]?.let {
            when {
                it < 1.7 -> 0
                it <= 2.3 -> 1
                else -> 2
            }
        } ?: values["PTP"]?.let {
            when {
                it > 70.0 -> 0
                it >= 40.0 -> 1
                else -> 2
            }
        },
    )
}
