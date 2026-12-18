package com.keiichi.medguidelines.data

/**
 * 検査結果の写真から読み取る 1 項目の決まり。
 * 同じ [key] の決まりを複数並べると、上から順に試す（「PT活性」が無ければ「PT ... %」など）。
 */
class LabItemSpec(
    /** 結果のキー。MedGemma への指示と答えにもこの名前を使う（英大文字） */
    val key: String,
    /** MedGemma への説明（別名や、取り違えやすい項目） */
    val description: String,
    /** 行の中の項目名 */
    val label: Regex,
    /** 項目名のまわりにあれば別の項目とみなす語 */
    val exclude: Regex? = null,
    /** 切り出す候補の行を選ぶための、ゆるい項目名 */
    val looseLabel: Regex = label,
    /** 単位が書いてあれば、この形でなければならない */
    val unitPattern: Regex? = null,
    /** 単位が書いてあることを必須にする */
    val requireUnit: Boolean = false,
    /** 画面で使う単位にそろえたあとの、ありうる値の範囲 */
    val plausible: ClosedFloatingPointRange<Double>,
    /** 印刷された値と単位を、画面で使う単位にそろえる */
    val toStandard: (value: Double, unit: String?) -> Double = { v, _ -> v },
)

object LabItemSpecs {
    private fun r(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    private val albumin = LabItemSpec(
        key = "ALB",
        description = "serum albumin (アルブミン, Alb). NOT A/G ratio, NOT urine albumin",
        label = r("""(\bALB(UMIN)?\b|アルブミン)"""),
        exclude = r("""(A/G|比|グロブリン|尿|U-?ALB|微量|GLOBUL|RATIO|URINE|MICRO|CREAT)"""),
        looseLabel = r("""(ALB|アルブ)"""),
        unitPattern = r("""^(g/dl|g/l)"""),
        plausible = 0.5..7.0,
        toStandard = { v, unit -> if (unit.equals("g/l", ignoreCase = true)) v / 10.0 else v },
    )

    /** Child-Pugh: 総ビリルビン (mg/dL)・アルブミン (g/dL)・PT-INR・PT 活性 (%) */
    val CHILD_PUGH = listOf(
        LabItemSpec(
            key = "TBIL",
            description = "total bilirubin (総ビリルビン, T-Bil, Bilirubin Total). NOT direct or indirect bilirubin (D-Bil, 直接, 間接)",
            label = r("""(\bT[-.･・\s]?BIL|総ビリ|TOTAL\s*BIL|BILI\w*,?\s*(\(\s*)?TOTAL)"""),
            exclude = r("""(D[-.･・\s]?BIL|I[-.･・\s]?BIL|直接|間接|抱合|DIRECT|INDIRECT|CONJUGATED)"""),
            looseLabel = r("""(BIL|ビリ)"""),
            unitPattern = r("""^(mg/dl|[uµμ]mol/l)"""),
            plausible = 0.05..40.0,
            toStandard = { v, unit -> if (unit?.contains("mol", ignoreCase = true) == true) v / 17.1 else v },
        ),
        albumin,
        LabItemSpec(
            key = "INR",
            description = "PT-INR",
            label = r("""INR"""),
            plausible = 0.5..15.0,
        ),
        LabItemSpec(
            key = "PTP",
            description = "PT activity % (PT活性, Prothrombin activity)",
            label = r("""(PT\s*活性|PT\s*%|PT\s*\(\s*%\s*\)|プロトロンビン.{0,6}活性|PT[-\s]?ACT|PROTHROMBIN\s*(TIME\s*)?(\(\s*%\s*\)|%|ACTIVITY))"""),
            exclude = r("""(INR|秒|sec)"""),
            looseLabel = r("""(\bPT\b|PT[-\s(%活]|PROTHROMBIN|プロトロンビン)"""),
            plausible = 5.0..200.0,
        ),
        // 「PT」だけの行で、単位が % のもの（「PT  58 %」）
        LabItemSpec(
            key = "PTP",
            description = "PT activity %",
            label = r("""^\W*PT\b(?!\s*-?\s*INR)"""),
            unitPattern = r("""^%"""),
            requireUnit = true,
            plausible = 5.0..200.0,
        ),
    )

    /**
     * 下付きの ₂ ₃。OCR は感熱紙の下付き文字を記号に読み違える
     * （実機の RAPIDPoint 500 の印字で「pCO₂」→「pCO,」、「pO₂」→「pO」」、「HCO₃」→「HCO,」）。
     */
    // 記号やかな 1 文字（「,」「」」「ょ」など）に化けることもあるので、英数字と空白以外の 1 文字を許す
    // 英語の OCR は「pO₂」を「pOa」と読んだ（a のあとに文字が続かないときだけ）
    private const val SUB2 = """(?:2(?!\d)|[^A-Za-z0-9\s]|a(?![A-Za-z]))"""
    private const val SUB3 = """(?:3(?!\d)|[^A-Za-z0-9\s])"""

    /** mmHg にそろえる（kPa で印刷する機械がある） */
    private val toMmHg: (Double, String?) -> Double =
        { v, unit -> if (unit.equals("kpa", ignoreCase = true)) v * 7.50062 else v }

    /** 動脈血ガス分析: pH・PaO2・PaCO2 (mmHg)・HCO3・Na・K・Cl (mEq/L)・アルブミン (g/dL) */
    val BLOOD_GAS = listOf(
        LabItemSpec(
            key = "PH",
            description = "blood pH",
            label = Regex("""\b[pP][hH]\b"""),
            exclude = r("""(尿|URINE)"""),
            plausible = 6.5..8.0,
        ),
        LabItemSpec(
            key = "PO2",
            description = "PaO2 / pO2, partial pressure of OXYGEN (the row name has O2 without C). NOT pCO2, NOT sO2, NOT A-a gradient, NOT P/F ratio",
            // OCR は O を 0 と読むことが多い（実機で「pO2」→「p02」、「PaCO2」→「PaC02」、「HCO3」→「HC03」）
            label = r("""(\bP\s*[aA]?\s*[O0]\s*$SUB2|酸素分圧)"""),
            exclude = r("""(A-a|\(A|A/a|a/A|/\s*F|F\s*I?\s*[O0]2|P/F|ALVEOL|AaD[O0]2|\bs[O0]2|Sa[O0]2)"""),
            looseLabel = r("""(P\s*a?\s*[O0]\s*$SUB2|酸素分圧)"""),
            unitPattern = r("""^(mmhg|kpa|torr)"""),
            plausible = 10.0..700.0,
            toStandard = toMmHg,
        ),
        LabItemSpec(
            key = "PCO2",
            description = "PaCO2 / pCO2, partial pressure of CARBON DIOXIDE (the row name has CO2). NOT pO2",
            label = r("""(\bP\s*[aA]?\s*C\s*[O0]\s*$SUB2|二酸化炭素分圧|炭酸ガス分圧)"""),
            exclude = r("""(tC[O0]|ET\s*C[O0]|TOTAL)"""),
            looseLabel = r("""(P\s*a?\s*C\s*[O0]\s*$SUB2|二酸化炭素|炭酸ガス)"""),
            unitPattern = r("""^(mmhg|kpa|torr)"""),
            plausible = 5.0..200.0,
            toStandard = toMmHg,
        ),
        LabItemSpec(
            key = "HCO3",
            description = "actual bicarbonate, printed as HCO3- or cHCO3-(P). NOT standard bicarbonate, which has \"st\" or \"std\" in its name such as cHCO3-(P,st) or SBC",
            // RAPIDPoint の「HCO₃ act」は H が落ちて「co, act」と読まれたことがある
            label = r("""(HC\s*[O0]\s*$SUB3|重炭酸|\bC[O0]\W{0,2}\s*act\b)"""),
            exclude = r("""(STD|\bst\b|,\s*st|STANDARD|SBC|標準)"""),
            unitPattern = r("""^(mm[oa0]l/l|meq/l)"""),
            plausible = 1.0..60.0,
        ),
        LabItemSpec(
            key = "NA",
            description = "sodium Na+ (ナトリウム)",
            label = r("""(\bc?Na\b|ナトリウム)"""), // 分析装置は「cNa+」と印字することがある
            exclude = r("""(尿|U-?Na|URINE)"""),
            unitPattern = r("""^(mm[oa0]l/l|meq/l)"""),
            plausible = 100.0..190.0,
        ),
        LabItemSpec(
            key = "K",
            description = "potassium K+ (カリウム)",
            label = r("""(\bc?K\b|カリウム)"""),
            exclude = r("""(尿|U-?K|URINE)"""),
            unitPattern = r("""^(mm[oa0]l/l|meq/l)"""),
            plausible = 1.0..10.0,
        ),
        LabItemSpec(
            key = "CL",
            description = "chloride Cl- (クロール)",
            label = r("""(\bc?C[lI1|]\b|クロール|塩素)"""),
            exclude = r("""(尿|U-?Cl|URINE)"""),
            unitPattern = r("""^(mm[oa0]l/l|meq/l)"""),
            plausible = 60.0..150.0,
        ),
        // OCR が「Cl」の l を落として「C 104 mmol/L」と読むことがある。単位が書いてある行だけ
        LabItemSpec(
            key = "CL",
            description = "chloride Cl-",
            label = r("""^\W*c?C\b"""),
            looseLabel = r("""^\W*c?C\b"""),
            unitPattern = r("""^(mm[oa0]l/l|meq/l)"""),
            requireUnit = true,
            plausible = 60.0..150.0,
        ),
        albumin,
    )
}
