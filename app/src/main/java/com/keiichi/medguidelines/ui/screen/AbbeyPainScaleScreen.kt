package com.keiichi.medguidelines.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavController
import com.keiichi.compose.MedGuidelinesTheme
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.data.AbbeyVersion
import com.keiichi.medguidelines.data.abbeyJapaneseVersion
import com.keiichi.medguidelines.data.abbeyOriginalVersion
import com.keiichi.medguidelines.data.abbeyVersionOptions
import com.keiichi.medguidelines.ui.component.MedGuidelinesScaffold
import com.keiichi.medguidelines.ui.component.ScoreBottomAppBarVariable
import com.keiichi.medguidelines.ui.component.TextAndUrl
import com.keiichi.medguidelines.ui.component.TitleTopAppBarVariable
import com.keiichi.medguidelines.ui.component.buttonAndScoreWithScoreDisplayed
import com.keiichi.medguidelines.ui.component.parseStyledString

@Composable
fun AbbeyPainScaleScreen(navController: NavController) {
    // Default to the Japanese version when the device language is Japanese.
    val isJapaneseLocale =
        LocalConfiguration.current.locales[0].language == "ja"

    var totalScore by remember { mutableIntStateOf(0) }
    var versionScore by remember { mutableIntStateOf(if (isJapaneseLocale) 1 else 0) }
    val version = if (versionScore == 1) abbeyJapaneseVersion else abbeyOriginalVersion

    val category = when (totalScore) {
        in 0..2 -> version.noPain
        in 3..7 -> version.mild
        in 8..13 -> version.moderate
        else -> version.severe
    }
    val displayText = buildAnnotatedString {
        append(parseStyledString(version.totalScore))
        append(": ")
        append(totalScore.toString())
        append(" (")
        append(parseStyledString(category))
        append(")")
    }

    MedGuidelinesScaffold(
        topBar = {
            TitleTopAppBarVariable(
                title = parseStyledString(R.string.abbeyPainScaleTitle),
                navController = navController,
                references = listOf(
                    TextAndUrl(R.string.abbeyOriginalRefTitle, R.string.abbeyOriginalUrl),
                    TextAndUrl(R.string.abbeyJapaneseRefTitle, R.string.abbeyJapaneseUrl),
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
            versionScore = buttonAndScoreWithScoreDisplayed(
                optionsWithScores = abbeyVersionOptions,
                title = R.string.abbeyVersion,
                titleNote = R.string.abbeyPainScaleNote,
                defaultSelectedOption =
                    if (isJapaneseLocale) R.string.abbeyJapaneseVersionLabel
                    else R.string.abbeyOriginalVersionLabel,
                isNumberDisplayed = false
            )
            // Re-create the item cards when the version changes so that their
            // selections belong to the option lists of the selected version.
            key(version) {
                totalScore = abbeyTotalScore(version)
            }
        }
    }
}

@Composable
private fun abbeyTotalScore(version: AbbeyVersion): Int {
    var total = 0
    for (item in version.items) {
        total += buttonAndScoreWithScoreDisplayed(
            optionsWithScores = item.options,
            title = item.title,
            titleNote = item.note,
        )
    }
    return total
}

@Preview
@Composable
fun AbbeyPainScaleScreenPreview() {
    MedGuidelinesTheme {
        AbbeyPainScaleScreen(navController = NavController(LocalContext.current))
    }
}
