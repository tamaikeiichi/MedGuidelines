package com.keiichi.medguidelines.ui.screen

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.keiichi.medguidelines.data.BloodGasFinding
import com.keiichi.medguidelines.data.BloodGasJudgement
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.ui.component.rememberInput
import com.keiichi.medguidelines.ui.component.LabPhotoScanCard
import com.keiichi.medguidelines.ui.component.LabScanItem
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.ui.component.InputValue
import com.keiichi.medguidelines.ui.component.InputValueEachDigitNPNN
import com.keiichi.medguidelines.ui.component.calculateFontSize
import com.keiichi.medguidelines.ui.component.MedGuidelinesCard
import com.keiichi.medguidelines.ui.component.MedGuidelinesScaffold
import com.keiichi.medguidelines.ui.component.NumberInTextField
import com.keiichi.medguidelines.ui.component.TextInCard
import com.keiichi.medguidelines.ui.component.TitleTopAppBar
import com.keiichi.medguidelines.ui.component.parseStyledString
import com.keiichi.medguidelines.ui.component.TextAndUrl

@Composable
fun BloodGasAnalysisScreen(navController: NavController) {
    val focusManager = LocalFocusManager.current
    MedGuidelinesScaffold(
        topBar = {
            TitleTopAppBar(
                title = R.string.bloodGasAnalysisTitle,
                navController = navController,
                references = listOf(
                    TextAndUrl(R.string.bloodGasAnalysisRef, R.string.bloodGasAnalysisUrl)
                )
            )
        },
        modifier = Modifier
            .pointerInput(Unit) { // Use pointerInput with detectTapGestures
                detectTapGestures(
                    onTap = {
                        focusManager.clearFocus() // Clear focus on tap outside
                    }
                )
            },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxWidth(),
            contentPadding = PaddingValues(10.dp),
            state = rememberLazyListState()
        ) {
            item {
                BloodGasAnalysisInput()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BloodGasAnalysisInput() {
    val ph = rememberInput("bloodGas.ph") { mutableDoubleStateOf(7.41) }
    val paO2 = rememberInput("bloodGas.paO2") { mutableDoubleStateOf(100.0) }
    val paCo2 = rememberInput("bloodGas.paCo2") { mutableDoubleStateOf(40.0) }
    val hco3 = rememberInput("bloodGas.hco3") { mutableDoubleStateOf(24.0) }
    val na = rememberInput("bloodGas.na") { mutableDoubleStateOf(145.0) }
    val k = rememberInput("bloodGas.k") { mutableDoubleStateOf(4.5) }
    val cl = rememberInput("bloodGas.cl") { mutableDoubleStateOf(98.0) }
    val albumin = rememberInput("bloodGas.albumin") { mutableDoubleStateOf(3.9) }
    // すべての入力欄で数字の大きさを揃える
    val inputFontSize = calculateFontSize("")
    // pH の入力欄は外から値を変えても表示が変わらないので、写真から読んだら作り直す
    var phFieldVersion by remember { mutableIntStateOf(0) }

    LabPhotoScanCard(
        specs = LabItemSpecs.BLOOD_GAS,
        items = listOf(
            LabScanItem("PH", "pH", ""),
            LabScanItem("PO2", "PaO2", "mmHg"),
            LabScanItem("PCO2", "PaCO2", "mmHg"),
            LabScanItem("HCO3", "HCO3", "mEq/L"),
            LabScanItem("NA", "Na", "mEq/L"),
            LabScanItem("K", "K", "mEq/L"),
            LabScanItem("CL", "Cl", "mEq/L"),
            LabScanItem("ALB", "Alb", "g/dL"),
        ),
        description = R.string.labScanDescriptionBloodGas,
        // 読めなかった項目に、初期値や前の検体の値を残さない（判定に使われてしまう）
        onNewReading = {
            listOf(ph, paO2, paCo2, hco3, na, k, cl, albumin).forEach { it.doubleValue = Double.NaN }
            phFieldVersion++
        },
    ) { found ->
        val values = found.mapValues { it.value.value }
        values["PH"]?.let { ph.doubleValue = it; phFieldVersion++ }
        values["PO2"]?.let { paO2.doubleValue = it }
        values["PCO2"]?.let { paCo2.doubleValue = it }
        values["HCO3"]?.let { hco3.doubleValue = it }
        values["NA"]?.let { na.doubleValue = it }
        values["K"]?.let { k.doubleValue = it }
        values["CL"]?.let { cl.doubleValue = it }
        values["ALB"]?.let { albumin.doubleValue = it }
    }

    BloodGasAnalysisCard(
        bloodGasAnalysisContent = {
            MedGuidelinesCard {
                FlowRow(
                    modifier = Modifier
                        .padding(4.dp),
                    itemVerticalAlignment = Alignment.Bottom
                ) {
                    key(phFieldVersion) {
                        InputValueEachDigitNPNN(
                            label = R.string.ph, value = ph, unit = R.string.space,
                            fontSize = inputFontSize
                        )
                    }
                    InputValue(
                        label = R.string.po2, value = paO2, japaneseUnit = R.string.mmhg,
                        fontSize = inputFontSize
                    )
                    InputValue(
                        label = R.string.pco2, value = paCo2, japaneseUnit = R.string.mmhg,
                        fontSize = inputFontSize
                    )
                    InputValue(
                        label = R.string.hco3, value = hco3, japaneseUnit = R.string.meql,
                        fontSize = inputFontSize
                    )
                    InputValue(
                        label = R.string.na, value = na, japaneseUnit = R.string.meql,
                        fontSize = inputFontSize
                    )
                    InputValue(
                        label = R.string.k, value = k, japaneseUnit = R.string.meql,
                        fontSize = inputFontSize
                    )
                    InputValue(
                        label = R.string.cl, value = cl, japaneseUnit = R.string.meql,
                        fontSize = inputFontSize
                    )
                    InputValue(
                        label = R.string.albumin, value = albumin, japaneseUnit = R.string.gdL,
                        fontSize = inputFontSize
                    )
                }
            }
        }
    )
    val findings = BloodGasJudgement.judge(
        ph = ph.doubleValue, paO2 = paO2.doubleValue, paCo2 = paCo2.doubleValue, hco3 = hco3.doubleValue,
        na = na.doubleValue, cl = cl.doubleValue, albumin = albumin.doubleValue,
    )
    findings.forEach { finding ->
        key(finding) {
            when (finding) {
                BloodGasFinding.PhMissing -> WarningCard(R.string.bloodGasPhMissing)
                BloodGasFinding.Hco3Missing -> WarningCard(R.string.bloodGasHco3Missing)
                BloodGasFinding.Paco2Missing -> WarningCard(R.string.bloodGasPaco2Missing)
                BloodGasFinding.CompensationNeedsPaco2 -> WarningCard(R.string.bloodGasCompensationNeedsPaco2)
                BloodGasFinding.AnionGapNeedsNaCl -> WarningCard(R.string.bloodGasAnionGapNeedsNaCl)
                BloodGasFinding.AlbuminMissing -> WarningCard(R.string.bloodGasAlbuminMissing)
                BloodGasFinding.Pao2Missing -> WarningCard(R.string.bloodGasPao2Missing)
                BloodGasFinding.Inconsistent -> WarningCard(R.string.bloodGasInconsistent)
                BloodGasFinding.CauseUndetermined -> TextInCard(R.string.bloodGasCauseUndetermined)
                BloodGasFinding.Acidemia -> TextInCard(R.string.acidemia)
                BloodGasFinding.Alkalemia -> TextInCard(R.string.alkalemia)
                BloodGasFinding.MetabolicAcidosis -> TextInCard(R.string.metabolicAcidosis)
                BloodGasFinding.MetabolicAlkalosis -> TextInCard(R.string.metabolicAlkalosis)
                BloodGasFinding.RespiratoryAcidosis -> TextInCard(R.string.respiratoryAcidosis)
                BloodGasFinding.RespiratoryAlkalosis -> TextInCard(R.string.respiratoryAlkalosis)
                BloodGasFinding.AdditionalRespiratoryAcidosis -> TextInCard(R.string.additionalRespiratoryAcidosis)
                BloodGasFinding.AdditionalRespiratoryAlkalosis -> TextInCard(R.string.additionalRespiratoryAlkalosis)
                BloodGasFinding.AdditionalMetabolicAcidosis -> TextInCard(R.string.additionalMetabolicAcidosis)
                BloodGasFinding.AdditionalMetabolicAlkalosis -> TextInCard(R.string.additionalMetabolicAlkalosis)
                BloodGasFinding.AcuteRespiratoryAcidosis -> TextInCard(R.string.acuteRespiratoryAcidosis)
                BloodGasFinding.ChronicRespiratoryAcidosis -> TextInCard(R.string.chronicRespiratoryAcidosis)
                BloodGasFinding.AcuteRespiratoryAlkalosis -> TextInCard(R.string.acuteRespiratoryAlkalosis)
                BloodGasFinding.ChronicRespiratoryAlkalosis -> TextInCard(R.string.chronicRespiratoryAlkalosis)
                BloodGasFinding.MetabolicAlkalosisAndRespiratoryAcidosis ->
                    TextInCard(R.string.metabolicAlkalosisAndRespiratoryAcidosis)
                BloodGasFinding.MetabolicAcidosisAndRespiratoryAlkalosis ->
                    TextInCard(R.string.metabolicAcidosisAndRespiratoryAlkalosis)
                BloodGasFinding.NormalAnionGap -> UrineAnionGapJudgement()
                BloodGasFinding.HighAnionGap -> BloodGasAnalysisCard(
                    bloodGasAnalysisContent = {
                        Column {
                            BloodGasAnalysisText(R.string.highAnionGap)
                            BloodGasAnalysisText(R.string.highAnionGapDDx)
                        }
                    }
                )
                BloodGasFinding.AaDifference -> AaDifferenceJudgement(paO2.doubleValue, paCo2.doubleValue)
            }
        }
    }
}

/** 値が足りない・合わないことの知らせ */
@Composable
private fun WarningCard(text: Int) = TextInCard(text, MaterialTheme.colorScheme.errorContainer)

@Composable
private fun UrineAnionGapJudgement() {
    TextInCard(R.string.normalAnionGap)
    val urineNa = rememberInput("bloodGas.urineNa") { mutableDoubleStateOf(20.0) }
    val urineK = rememberInput("bloodGas.urineK") { mutableDoubleStateOf(4.0) }
    val urineCl = rememberInput("bloodGas.urineCl") { mutableDoubleStateOf(90.0) }
    BloodGasAnalysisCard(
        bloodGasAnalysisContent = {
            FlowRow(
                modifier = Modifier
                    .padding(4.dp)
            ) {
                NumberInTextField(
                    label = R.string.urineNa, value = urineNa, width = 120,
                )
                NumberInTextField(
                    label = R.string.urineK, value = urineK, width = 120,
                )
                NumberInTextField(
                    label = R.string.urineCl, value = urineCl, width = 120,
                )
            }
        }
    )
    val urineAnionGap = urineNa.doubleValue - urineCl.doubleValue + urineK.doubleValue
    if (urineAnionGap >= 0) {
        TextInCard(R.string.rta)
    } else {
        TextInCard(R.string.urinaryAnionGapNegativeDDx)
    }
}

/**
 * A-aDO2 = 150 − PaO2 − 1.25 × PaCO2（海抜0 m，室内気）
 * 正常は ≤10 mmHg（高齢者は ≤20 mmHg）
 */
@Composable
private fun AaDifferenceJudgement(paO2: Double, paCo2: Double) {
    val age = rememberInput("bloodGas.age") { mutableDoubleStateOf(65.0) }
    BloodGasAnalysisCard(
        bloodGasAnalysisContent = {
            FlowRow(
                modifier = Modifier
                    .padding(4.dp)
            ) {
                NumberInTextField(
                    label = R.string.age, value = age, width = 120,
                )
            }
        }
    )
    val aaDifference = 150 - paO2 - 1.25 * paCo2
    val upperLimit = if (age.doubleValue >= 65) 20.0 else 10.0
    if (aaDifference <= upperLimit) {
        TextInCard(R.string.HyperventilationWithoutIntrinsicLungDisease)
    } else {
        TextInCard(R.string.HyperventilationWithIntrinsicLungDiseaseVentilationPerfusionMismatchOrBoth)
    }
}

@Composable
fun BloodGasAnalysisText(text: Int) {
    Text(
        text = parseStyledString(text),
        modifier = Modifier
            .padding(10.dp)
    )
}

@Composable
fun BloodGasAnalysisCard(bloodGasAnalysisContent: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .padding(4.dp)
            .fillMaxWidth(),
    ) {
        bloodGasAnalysisContent()
    }
}


@Preview
@Composable
fun BloodGasAnalysisScreenPreview() {
    BloodGasAnalysisScreen(navController = NavController(LocalContext.current))
}
