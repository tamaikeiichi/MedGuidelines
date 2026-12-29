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
    /** 負の値がありうる（BE）。数値の直前の「-」を符号として読む */
    val signed: Boolean = false,
    /**
     * 値を探すときに読み飛ばす部分（血小板の「×10^4/µL」の 10 や 4 を値と取り違えないため）。
     * 数値の直後に知っている単位が無ければ、ここに当てはまった文字を単位として [toStandard] に渡す。
     */
    val skip: Regex? = null,
    /** 用紙のどこかにこれがあれば、この項目は読まない（血液ガスの用紙のイオン化 Ca） */
    val notOnSheetWith: Regex? = null,
    /** 必ず小数で印刷される項目（BE）。どの読みにも小数点が無ければ読まない */
    val alwaysDecimal: Boolean = false,
    /**
     * 手書きで記入されることが多い項目（身長・体重）。読みの過半数がそろったときだけ使い、
     * MedGemma だけが読めた値も「確認が必要」として使う。
     */
    val handwritten: Boolean = false,
    /** 値を探す前に、行の文字を直す */
    val prepare: ((String) -> String)? = null,
    /** 項目名と値の間にこれがあれば、値はその項目のもの */
    val stopAt: Regex? = null,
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

    private val po2 = LabItemSpec(
        key = "PO2",
        description = "PaO2 / pO2, partial pressure of OXYGEN (the row name has O2 without C). NOT pCO2, NOT sO2, NOT A-a gradient, NOT P/F ratio",
        // OCR は O を 0 と読むことが多い（実機で「pO2」→「p02」、「PaCO2」→「PaC02」、「HCO3」→「HC03」）
        // 下付きの 2 がまるごと落ちて「pO 88.0」になることもある
        label = r("""(\bP\s*[aA]?\s*[O0](?:\s*$SUB2|(?=\s+\d))|酸素分圧)"""),
        exclude = r("""(\bP\s*A?\s*C\s*[O0]|A-a|\(A|A/a|a/A|/\s*F|F\s*I?\s*[O0]2|P/F|ALVEOL|AaD[O0]2|\bs[O0]2|Sa[O0]2)"""),
        looseLabel = r("""(P\s*a?\s*[O0]\s*$SUB2|酸素分圧)"""),
        unitPattern = r("""^(mmhg|kpa|torr)"""),
        plausible = 10.0..700.0,
        toStandard = toMmHg,
    )

    /** 動脈血ガス分析: pH・PaO2・PaCO2 (mmHg)・HCO3・Na・K・Cl (mEq/L)・アルブミン (g/dL) */
    val BLOOD_GAS = listOf(
        LabItemSpec(
            key = "PH",
            description = "blood pH",
            label = Regex("""\b[pP][hH]\b"""),
            exclude = r("""(尿|URINE)"""),
            plausible = 6.5..8.0,
        ),
        po2,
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
            plausible = 0.1..60.0, // 重い代謝性アシドーシスでは 1 を下回って印字されることがある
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

    /** 血小板の単位（「×10^4/µL」「万/µL」「×10^3/µL」「10^9/L」）。NFKC で「10⁴」は「104」になる */
    // 「10^3/µL」の ^ は " などと読まれ、値にくっつくこともある（「243 10^3/µL」→「24310"3/uL」）
    private const val POWER = """10\s*[\^E*"'”“’‘°`~]{0,2}\s*"""
    private val plateletUnit = r(
        """(?:[x×*]\s*)?$POWER[349]\s*/\s*(?:[uμ]l|mm3|l)\b|万\s*/\s*[uμ]l|[x×*]\s*$POWER[349]|/\s*(?:[uμ]l|mm3)\b"""
    )
    private val tenToThe = Regex("""$POWER([349])""", RegexOption.IGNORE_CASE)

    /** 血小板を 10^4/µL（万/µL）にそろえる */
    internal fun plateletTo10e4(v: Double, unit: String?): Double {
        val u = unit?.replace(" ", "")
        val power = u?.let { tenToThe.find(it)?.groupValues?.get(1) }
        return when {
            u != null && "万" in u -> v
            power == "4" -> v
            power == "3" || power == "9" -> v / 10.0
            u != null && v >= 1000 -> v / 10000.0 // 「85000 /µL」
            // 単位が読めないとき: 日本の用紙は 10^4/µL（12.3）、海外の用紙は 10^3/µL（123）が多い
            v >= 100 -> v / 10.0
            else -> v
        }
    }

    /**
     * 急性膵炎の予後因子: BE・PaO2（血液ガス）、BUN・Cr・LDH・Ca・CRP（生化学）、血小板（血算）。
     * 用紙が分かれていることが多いので、どれか 1 枚でも読めた項目だけを返す。
     */
    val ACUTE_PANCREATITIS = listOf(
        LabItemSpec(
            key = "BE",
            description = "base excess (BE, BE(B), BEecf, ABE, SBE, cBase(Ecf)). It is often negative: copy the minus sign. NOT HCO3",
            // 「BE(B)」の括弧が C と読まれて「BECB)」になることがある
            // 大文字だけ。eGFR の単位「mL/分/1.73m^2」が「et Be」と読まれたことがある
            label = r("""(\b(?-i:[AS]?BE)(?=[^A-Za-z]|CB\)|ecf|act|vt|vv|$)|\bcBase|BASE\s*EXCESS|塩基過剰)"""),
            unitPattern = r("""^(mm[oa0]l/l|meq/l)"""),
            plausible = -40.0..40.0,
            signed = true,
            alwaysDecimal = true,
        ),
        po2,
        LabItemSpec(
            key = "BUN",
            description = "blood urea nitrogen (BUN, UN, 尿素窒素). NOT the BUN/Cre ratio, NOT urine values",
            label = r("""(\bBUN\b|\bUN\b|尿素窒素|UREA\s*N)"""),
            exclude = r("""(/|比|RATIO|尿中|URINE|U-)"""),
            unitPattern = r("""^(mg/dl|mm[oa0]l/l)"""),
            plausible = 1.0..300.0,
            // 尿素 (mmol/L) → BUN (mg/dL)
            toStandard = { v, unit -> if (unit?.contains("mol", ignoreCase = true) == true) v * 2.8 else v },
        ),
        LabItemSpec(
            key = "CRE",
            description = "serum creatinine (CRE, Cr, クレアチニン). NOT creatine kinase (CK), NOT eGFR, NOT creatinine clearance, NOT urine creatinine",
            label = r("""(\bCRE(A|AT|ATININE)?\b|\bCr\b|クレアチ(?!ンキ))"""), // 「ニン」は「ニ」「ーン」「ニラ」などと読まれる
            exclude = r("""(CK|KINASE|キナーゼ|GFR|CCR|クリアランス|CLEARANCE|尿|URINE|/|比|RATIO)"""),
            unitPattern = r("""^(mg/dl|[uµμ]mol/l)"""),
            plausible = 0.1..25.0,
            toStandard = { v, unit -> if (unit?.contains("mol", ignoreCase = true) == true) v / 88.4 else v },
        ),
        LabItemSpec(
            key = "LDH",
            description = "lactate dehydrogenase (LDH, LD, 乳酸脱水素酵素). NOT LDH isoenzymes",
            label = r("""(\bLDH?\b|乳酸脱水素)"""),
            exclude = r("""(アイソ|ISO|LDL)"""),
            plausible = 30.0..30000.0,
        ),
        LabItemSpec(
            key = "PLT",
            description = "platelet count (PLT, 血小板). Copy the unit, such as ×10^4/µL or ×10^3/µL",
            label = r("""(\bPLT|血小板(?!凝集)|PLATELET)"""),
            exclude = r("""(MPV|PCT|PDW|P-LCR|凝集|容積|大型)"""),
            skip = plateletUnit,
            plausible = 0.1..200.0,
            toStandard = ::plateletTo10e4,
        ),
        LabItemSpec(
            key = "CA",
            description = "serum TOTAL calcium (Ca, カルシウム). NOT ionized calcium (iCa, Ca++, Ca2+, イオン化), NOT corrected calcium (補正), NOT tumor markers such as CA19-9",
            // 腫瘍マーカー（CA19-9 など）と、血液ガスのイオン化 Ca（「Ca(7.4)」）を除く
            label = r("""(\bCa\b(?!\s*(?:19\s*-\s*9|125|15\s*-\s*3|72\s*-\s*4|50\b|54\b|242|602|\(\s*7\.4))|カルシウム|CALCIUM)"""),
            // 「Ca++」の + は * や t、" などと読まれる
            exclude = r("""(\+|\bCa[*"'”“^°•#†]|ION|イオン|補正|CORR|尿|URINE|ADJ)"""),
            unitPattern = r("""^(mg/dl|mm[oa0]l/l)"""),
            plausible = 3.0..20.0,
            // 血液ガスの用紙の Ca はイオン化 Ca（mg/dL で印刷する機械があり、値だけでは区別できない）
            notOnSheetWith = r("""(\(\s*7\.?4\s*\)|OXIMETRY|RAPID\s*P|\bP\s*A?\s*C\s*[O0]\s*$SUB2)"""),
            // mmol/L で 1.6 未満ならイオン化 Ca とみなして読まない
            toStandard = { v, unit ->
                if (unit?.contains("mol", ignoreCase = true) == true) {
                    if (v < 1.6) Double.NaN else v * 4.008
                } else v
            },
        ),
        LabItemSpec(
            key = "CRP",
            description = "C-reactive protein (CRP)",
            label = r("""(\bCRP\b|C\s*反応性)"""),
            unitPattern = r("""^(mg/dl|mg/l)"""),
            plausible = 0.0..60.0,
            toStandard = { v, unit -> if (unit.equals("mg/l", ignoreCase = true)) v / 10.0 else v },
        ),
    )
}
