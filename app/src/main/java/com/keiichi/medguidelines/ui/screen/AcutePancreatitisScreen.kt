package com.keiichi.medguidelines.ui.screen


import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.data.AcutePancreatitisLabExtraction
import com.keiichi.medguidelines.data.FoundValue
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.PancreatitisLabFactor
import com.keiichi.medguidelines.ui.component.rememberInput
import com.keiichi.medguidelines.ui.component.LabPhotoScanCard
import com.keiichi.medguidelines.ui.component.LabScanItem
import com.keiichi.medguidelines.ui.component.RadioButtonAndExpandWithScoreDisplayed
import androidx.compose.material3.TextButton
import java.util.Locale
import com.keiichi.medguidelines.data.CTGradeInflammation
import com.keiichi.medguidelines.data.LabelAndScore
import com.keiichi.medguidelines.data.CTGradePoorContrast
import com.keiichi.medguidelines.data.noYes
import com.keiichi.medguidelines.ui.component.GraphAndThreshold
import com.keiichi.medguidelines.ui.component.MedGuidelinesScaffold
import com.keiichi.medguidelines.ui.component.RadioButtonAndExpand
import com.keiichi.medguidelines.ui.component.ResultBottomAppBar
import com.keiichi.medguidelines.ui.component.TitleTopAppBar
import com.keiichi.medguidelines.ui.component.TextAndUrl
import com.keiichi.medguidelines.ui.component.cardModifier

@Composable
fun AcutePancreatitisScreen(navController: NavController) {
    var gradeByScore by remember { mutableStateOf("") }
    var cTGradeNumeric by remember { mutableIntStateOf(0) }
    var prognosticFactor by remember { mutableIntStateOf(0) }
    // 予後因子の選択（0 = なし、1 = あり）。写真の読み取りで決め直せるよう、ここで持つ
    var selected by rememberInput("acutePancreatitis.selected") {
        mutableStateOf(List(acutePancreatitisPrognosticFactorRadioButtonAndTitleAndNote.size) { 0 })
    }
    // 今までに写真から読んだ値（何枚かに分けて読める）
    var readValues by rememberInput("acutePancreatitis.readValues") { mutableStateOf<Map<String, FoundValue>>(emptyMap()) }

    MedGuidelinesScaffold(
        topBar = {
            TitleTopAppBar(
                title = R.string.acutePancreatitisTitle,
                navController = navController,
                references = listOf(
                    TextAndUrl(R.string.space, R.string.space)
                )
            )
        },
        bottomBar = {
            ResultBottomAppBar(
               // barHeight = 100.dp
            ) {

                Text(
                    text = "$gradeByScore${stringResource(id = R.string.acutePancreatitis)}\nCT Grade $cTGradeNumeric",
                    fontSize = 30.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 1.2.em,
                )
            }
        }
    ) { innerPadding ->
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
        ) {

            LabPhotoScanCard(
                specs = LabItemSpecs.ACUTE_PANCREATITIS,
                items = listOf(
                    LabScanItem("BE", "BE", "mmol/L"),
                    LabScanItem("PO2", "PaO2", "mmHg"),
                    LabScanItem("BUN", "BUN", "mg/dL"),
                    LabScanItem("CRE", "Cr", "mg/dL"),
                    LabScanItem("LDH", "LDH", "U/L"),
                    LabScanItem("PLT", "Plt", "×10⁴/µL"),
                    LabScanItem("CA", "Ca", "mg/dL"),
                    LabScanItem("CRP", "CRP", "mg/dL"),
                ),
                description = R.string.labScanDescriptionPancreatitis,
            ) { found ->
                // 生化学と血液ガスは別の用紙のことが多い。前に読んだ値は残し、新しく読めた項目の因子だけ決め直す
                readValues = AcutePancreatitisLabExtraction.merge(readValues, found)
                val updated = AcutePancreatitisLabExtraction.update(readValues, found.keys)
                selected = selected.mapIndexed { i, current ->
                    val factor = PancreatitisLabFactor.entries.getOrNull(i)
                    updated[factor]?.let { if (it) 1 else 0 } ?: current
                }
            }
            if (readValues.isNotEmpty()) {
                TextButton(
                    onClick = { readValues = emptyMap() },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) { Text(stringResource(R.string.labScanClearValues)) }
            }

            acutePancreatitisPrognosticFactorRadioButtonAndTitleAndNote.forEachIndexed { i, data ->
                val factor = PancreatitisLabFactor.entries.getOrNull(i)
                val readText = factor?.let { pancreatitisReadText(it, readValues) }
                RadioButtonAndExpandWithScoreDisplayed(
                    options = acutePancreatitisNoYesScore,
                    selectedOption = acutePancreatitisNoYesScore[selected[i]],
                    onOptionSelected = { option ->
                        selected = selected.toMutableList().also { it[i] = acutePancreatitisNoYesScore.indexOf(option) }
                    },
                    title = data.title,
                    titleNote = data.titleNote,
                    cardColor = MaterialTheme.colorScheme.onSecondary,
                    optionsTrailing = readText?.let { text ->
                        {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (factor == PancreatitisLabFactor.PAO2 && readValues["PO2"]?.venous == true)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
            }
            prognosticFactor = selected.sum()

            var CTGrade = 0
            for (data in acutePancreatitisCTGradeRadioButtonAndTitleAndNote) {
                acutePancreatitisButtonAndScore(data)
                CTGrade += data.score
            }

            Card(
                modifier = Modifier.cardModifier(),
                colors = CardDefaults.cardColors(
                    containerColor =MaterialTheme.colorScheme.onPrimary,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text(
                    text = stringResource(R.string.prognosticFactor),
                    modifier = Modifier.textModifier(),
                    color = MaterialTheme.colorScheme.primary
                )
                GraphAndThreshold(
                    maxValue = 9.0F,
                    minValue = 0.0F,
                    firstThreshold = 3.0F,
                    firstLabel = stringResource(R.string.space),
                    secondLabel = stringResource(R.string.severe),
                    score = prognosticFactor.toDouble(),
                )
            }
            gradeByScore = if (prognosticFactor >= 3 || CTGrade >= 2) {
                stringResource(R.string.severe)
            } else {
                stringResource(R.string.mild)
            }

            cTGradeNumeric = when (CTGrade) {
                in 0..1 -> 1
                in 2..2 -> 2
                else -> 3

            }
        }
    }
}

data class AcutePancreatitisData(
    val radioOptions: List<Int>, val title: Int, val titleNote: Int, var score: Int = 0
)

// Each prognostic factor scores 1 point when present.
private val acutePancreatitisNoYesScore = listOf(
    LabelAndScore(labelResId = R.string.no, score = 0),
    LabelAndScore(labelResId = R.string.yes, score = 1),
)

val acutePancreatitisPrognosticFactorRadioButtonAndTitleAndNote = listOf(
    AcutePancreatitisData(noYes, R.string.acutePancreatitisBaseExcessTitle, R.string.space),
    AcutePancreatitisData(noYes, R.string.acutePancreatitisPaO2Title, R.string.space),
    AcutePancreatitisData(noYes, R.string.acutePancreatitisBUNTitle, R.string.space),
    AcutePancreatitisData(noYes, R.string.acutePancreatitisLDHTitle, R.string.space),
    AcutePancreatitisData(noYes, R.string.acutePancreatitisPltTitle, R.string.space),
    AcutePancreatitisData(noYes, R.string.acutePancreatitisCaTitle, R.string.space),
    AcutePancreatitisData(noYes, R.string.acutePancreatitisCRPTitle, R.string.space),
    AcutePancreatitisData(
        noYes,
        R.string.acutePancreatitisSIRSTitle,
        R.string.acutePancreatitisSIRSTitleNote
    ),
    AcutePancreatitisData(noYes, R.string.acutePancreatitisAgeTitle, R.string.space),
)

val acutePancreatitisCTGradeRadioButtonAndTitleAndNote = listOf(
    AcutePancreatitisData(
        CTGradeInflammation,
        R.string.acutePancreatitisCTGradeInflammationTitle,
        R.string.space
    ),
    AcutePancreatitisData(
        CTGradePoorContrast,
        R.string.acutePancreatitisCTGradePoorContrastTitle,
        R.string.acutePancreatitisCTGradePoorContrastTitleNote
    ),
)

@Composable
fun acutePancreatitisButtonAndScore(
    data: AcutePancreatitisData
): AcutePancreatitisData {
    val radioOptions: List<Int> = data.radioOptions
    var selectedOption by rememberInput("acutePancreatitis.${data.title}") { mutableStateOf(radioOptions[0]) }
    RadioButtonAndExpand(
        radioOptions,
        selectedOption,
        { selectedOption = it },
        data.title,
        data.titleNote,

    )
    data.score = radioOptions.indexOf(selectedOption).coerceAtLeast(0)
    return data
}

/** 予後因子の選択肢の右に出す、写真から読んだ値。読んでいなければ null */
@Composable
private fun pancreatitisReadText(factor: PancreatitisLabFactor, values: Map<String, FoundValue>): String? {
    fun n(key: String) = values[key]?.value?.let { formatLabValue(it) }
    return when (factor) {
        PancreatitisLabFactor.BASE_EXCESS -> n("BE")?.let { "BE $it" }
        PancreatitisLabFactor.PAO2 -> n("PO2")?.let {
            // 別の用紙を続けて撮ると読み取りカードの警告は消えるので、ここにも残す
            if (values["PO2"]?.venous == true) stringResource(R.string.labScanVenousPo2, it) else "PaO₂ $it"
        }
        PancreatitisLabFactor.BUN_CR -> listOfNotNull(n("BUN")?.let { "BUN $it" }, n("CRE")?.let { "Cr $it" })
            .takeIf { it.isNotEmpty() }?.joinToString(" / ")
        PancreatitisLabFactor.LDH -> n("LDH")?.let { ldh ->
            val upper = formatLabValue(AcutePancreatitisLabExtraction.ldhUpperLimit(values))
            val limit = if (values["LDH"]?.upperLimit != null) stringResource(R.string.labScanUpperLimit, upper)
            else stringResource(R.string.labScanUpperLimitDefault, upper)
            "LDH $ldh ($limit)"
        }
        PancreatitisLabFactor.PLATELET -> n("PLT")?.let { "Plt $it ×10⁴/µL" }
        PancreatitisLabFactor.CALCIUM -> n("CA")?.let { "Ca $it" }
        PancreatitisLabFactor.CRP -> n("CRP")?.let { "CRP $it" }
    }
}

/** 「-5.20」→「-5.2」、「520.0」→「520」 */
private fun formatLabValue(v: Double): String =
    String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.').replace("-", "−")

@Preview
@Composable
fun AcutePancreatitisScreenPreview() {
    AcutePancreatitisScreen(navController = NavController(LocalContext.current))
}