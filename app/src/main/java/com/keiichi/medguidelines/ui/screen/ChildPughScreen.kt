package com.keiichi.medguidelines.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.data.ChildPughLabExtraction
import com.keiichi.medguidelines.data.LabItemSpecs
import com.keiichi.medguidelines.data.albuminGrade
import com.keiichi.medguidelines.data.ascitesGrade
import com.keiichi.medguidelines.data.bilirubinGrade
import com.keiichi.medguidelines.data.encephalopathyGrade
import com.keiichi.medguidelines.data.ptGrade
import com.keiichi.medguidelines.ui.component.rememberInput
import com.keiichi.medguidelines.ui.component.LabPhotoScanCard
import com.keiichi.medguidelines.ui.component.LabScanItem
import com.keiichi.medguidelines.ui.component.MedGuidelinesScaffold
import com.keiichi.medguidelines.ui.component.RadioButtonAndExpand
import com.keiichi.medguidelines.ui.component.ResultBottomAppBar
import com.keiichi.medguidelines.ui.component.TextAndUrl
import com.keiichi.medguidelines.ui.component.TitleTopAppBar

@Composable
fun ChildPughScreen(navController: NavController) {
    // 各項目の選択（ラジオボタンの位置 0..2）。写真の読み取り結果で上書きできるよう、ここで持つ。
    var bilirubin by rememberInput("childPugh.bilirubin") { mutableIntStateOf(0) }
    var albumin by rememberInput("childPugh.albumin") { mutableIntStateOf(0) }
    var pt by rememberInput("childPugh.pt") { mutableIntStateOf(0) }
    var ascites by rememberInput("childPugh.ascites") { mutableIntStateOf(0) }
    var encephalopathy by rememberInput("childPugh.encephalopathy") { mutableIntStateOf(0) }

    val totalScore = bilirubin + albumin + pt + ascites + encephalopathy + 5
    val childPughScoreABC = when (totalScore) {
        in 5..6 -> "A"
        in 7..9 -> "B"
        else -> "C"
    }

    MedGuidelinesScaffold(
        topBar = {
            TitleTopAppBar(
                title = R.string.childPughTitle,
                navController = navController,
                references = listOf(
                    TextAndUrl(R.string.space, R.string.space)
                )
            )
        },
        bottomBar = {
            ResultBottomAppBar {
                Text(
                    text = "Child-Pugh $childPughScoreABC ($totalScore)",
                    fontSize = 30.sp,
                    textAlign = TextAlign.Center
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
                specs = LabItemSpecs.CHILD_PUGH,
                items = listOf(
                    LabScanItem("TBIL", "T-Bil", "mg/dL"),
                    LabScanItem("ALB", "Alb", "g/dL"),
                    LabScanItem("INR", "PT-INR", ""),
                    LabScanItem("PTP", "PT", "%"),
                ),
                description = R.string.labScanDescriptionChildPugh,
            ) { found ->
                val values = found.mapValues { it.value.value }
                val grades = ChildPughLabExtraction.grade(values)
                grades.bilirubin?.let { bilirubin = it }
                grades.albumin?.let { albumin = it }
                grades.pt?.let { pt = it }
            }
            SelectableFactor(bilirubinGrade, bilirubin, { bilirubin = it }, R.string.bilirubinTitle)
            SelectableFactor(albuminGrade, albumin, { albumin = it }, R.string.albuminTitle)
            SelectableFactor(ptGrade, pt, { pt = it }, R.string.ptTitle, R.string.ptTitleNote)
            SelectableFactor(ascitesGrade, ascites, { ascites = it }, R.string.ascitesTitle)
            SelectableFactor(
                encephalopathyGrade, encephalopathy, { encephalopathy = it },
                R.string.encephalopaphyTitle, R.string.encephalopaphyTitleNote
            )
        }
    }
}

@Composable
private fun SelectableFactor(
    options: List<Int>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    title: Int,
    titleNote: Int = R.string.space,
) {
    RadioButtonAndExpand(
        radioOptions = options,
        selectedOption = options[selectedIndex],
        onOptionSelected = { onSelect(options.indexOf(it).coerceAtLeast(0)) },
        title = title,
        titleNote = titleNote,
    )
}

@Preview
@Composable
fun ChildPughScreenPreview() {
    ChildPughScreen(navController = NavController(LocalContext.current))
}
