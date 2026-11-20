package com.keiichi.medguidelines.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavController
import com.keiichi.compose.MedGuidelinesTheme
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.data.modRdos4AccessoryMuscle
import com.keiichi.medguidelines.data.modRdos4Grunting
import com.keiichi.medguidelines.data.modRdos4ParadoxicalBreathing
import com.keiichi.medguidelines.data.modRdos4RespiratoryRate
import com.keiichi.medguidelines.ui.component.Dimensions
import com.keiichi.medguidelines.ui.component.MedGuidelinesCard
import com.keiichi.medguidelines.ui.component.MedGuidelinesScaffold
import com.keiichi.medguidelines.ui.component.ScoreBottomAppBarVariable
import com.keiichi.medguidelines.ui.component.TextAndUrl
import com.keiichi.medguidelines.ui.component.TitleTopAppBarVariable
import com.keiichi.medguidelines.ui.component.buttonAndScoreWithScoreDisplayed
import com.keiichi.medguidelines.ui.component.cardModifier
import com.keiichi.medguidelines.ui.component.parseStyledString

@Composable
fun ModRdos4Screen(navController: NavController) {
    // Sum of half-points (points x 2); see ModRdos4Data.kt.
    var totalHalfPoints by remember { mutableIntStateOf(0) }
    val total = totalHalfPoints / 2.0

    val interpretation = when {
        total >= 6.0 -> R.string.modRdos4Likely
        total >= 4.0 -> R.string.modRdos4Possible
        else -> R.string.modRdos4BelowCutoff
    }
    val displayText = buildAnnotatedString {
        append("Score: ")
        append(total.toString())
        append(" (")
        append(parseStyledString(interpretation))
        append(")")
    }

    MedGuidelinesScaffold(
        topBar = {
            TitleTopAppBarVariable(
                title = parseStyledString(R.string.modRdos4Title),
                navController = navController,
                references = listOf(
                    TextAndUrl(R.string.modRdos4RefTitle, R.string.modRdos4Url),
                )
            )
        },
        bottomBar = {
            ScoreBottomAppBarVariable(displayText = displayText)
        }
    ) { innerPadding ->
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
        ) {
            MedGuidelinesCard(modifier = Modifier.cardModifier()) {
                Text(
                    text = parseStyledString(R.string.modRdos4Note),
                    modifier = Modifier.padding(Dimensions.textPadding)
                )
            }
            totalHalfPoints = modRdos4TotalHalfPoints()
        }
    }
}

@Composable
private fun modRdos4TotalHalfPoints(): Int {
    val grunting = buttonAndScoreWithScoreDisplayed(
        optionsWithScores = modRdos4Grunting,
        title = R.string.modRdos4GruntingTitle,
        isNumberDisplayed = false,
    )
    val respiratoryRate = buttonAndScoreWithScoreDisplayed(
        optionsWithScores = modRdos4RespiratoryRate,
        title = R.string.modRdos4RespiratoryRateTitle,
        isNumberDisplayed = false,
    )
    val accessoryMuscle = buttonAndScoreWithScoreDisplayed(
        optionsWithScores = modRdos4AccessoryMuscle,
        title = R.string.modRdos4AccessoryMuscleTitle,
        isNumberDisplayed = false,
    )
    val paradoxicalBreathing = buttonAndScoreWithScoreDisplayed(
        optionsWithScores = modRdos4ParadoxicalBreathing,
        title = R.string.modRdos4ParadoxicalBreathingTitle,
        isNumberDisplayed = false,
    )
    return grunting + respiratoryRate + accessoryMuscle + paradoxicalBreathing
}

@Preview
@Composable
fun ModRdos4ScreenPreview() {
    MedGuidelinesTheme {
        ModRdos4Screen(navController = NavController(LocalContext.current))
    }
}
