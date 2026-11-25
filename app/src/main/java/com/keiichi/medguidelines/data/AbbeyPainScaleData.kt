package com.keiichi.medguidelines.data

import androidx.annotation.StringRes
import com.keiichi.medguidelines.R

// Abbey Pain Scale
// Original: Abbey J et al. Int J Palliat Nurs 2004;10(1):6-13.
// Japanese version (APS-J): Takai Y et al. Geriatr Gerontol Int 2010;10:145-153.
// Both versions: 6 items scored 0-3, total 0-18.
// 0-2 no pain, 3-7 mild, 8-13 moderate, 14+ severe.

data class AbbeyItem(
    @StringRes val title: Int,
    @StringRes val note: Int,
    val options: List<LabelAndScore>,
)

data class AbbeyVersion(
    val items: List<AbbeyItem>,
    @StringRes val totalScore: Int,
    @StringRes val noPain: Int,
    @StringRes val mild: Int,
    @StringRes val moderate: Int,
    @StringRes val severe: Int,
)

val abbeyVersionOptions = listOf(
    LabelAndScore(labelResId = R.string.abbeyOriginalVersionLabel, score = 0),
    LabelAndScore(labelResId = R.string.abbeyJapaneseVersionLabel, score = 1),
)

private val abbeyOriginalOptions = listOf(
    LabelAndScore(labelResId = R.string.abbeyOriginalAbsent, score = 0),
    LabelAndScore(labelResId = R.string.abbeyOriginalMild, score = 1),
    LabelAndScore(labelResId = R.string.abbeyOriginalModerate, score = 2),
    LabelAndScore(labelResId = R.string.abbeyOriginalSevere, score = 3),
)

private val abbeyJapaneseOptions = listOf(
    LabelAndScore(labelResId = R.string.abbeyJapaneseAbsent, score = 0),
    LabelAndScore(labelResId = R.string.abbeyJapaneseMild, score = 1),
    LabelAndScore(labelResId = R.string.abbeyJapaneseModerate, score = 2),
    LabelAndScore(labelResId = R.string.abbeyJapaneseSevere, score = 3),
)

val abbeyOriginalVersion = AbbeyVersion(
    items = listOf(
        AbbeyItem(R.string.abbeyOriginalQ1, R.string.abbeyOriginalQ1Note, abbeyOriginalOptions),
        AbbeyItem(R.string.abbeyOriginalQ2, R.string.abbeyOriginalQ2Note, abbeyOriginalOptions),
        AbbeyItem(R.string.abbeyOriginalQ3, R.string.abbeyOriginalQ3Note, abbeyOriginalOptions),
        AbbeyItem(R.string.abbeyOriginalQ4, R.string.abbeyOriginalQ4Note, abbeyOriginalOptions),
        AbbeyItem(R.string.abbeyOriginalQ5, R.string.abbeyOriginalQ5Note, abbeyOriginalOptions),
        AbbeyItem(R.string.abbeyOriginalQ6, R.string.abbeyOriginalQ6Note, abbeyOriginalOptions),
    ),
    totalScore = R.string.abbeyOriginalTotalScore,
    noPain = R.string.abbeyOriginalNoPain,
    mild = R.string.abbeyOriginalMild,
    moderate = R.string.abbeyOriginalModerate,
    severe = R.string.abbeyOriginalSevere,
)

val abbeyJapaneseVersion = AbbeyVersion(
    items = listOf(
        AbbeyItem(R.string.abbeyJapaneseQ1, R.string.abbeyJapaneseQ1Note, abbeyJapaneseOptions),
        AbbeyItem(R.string.abbeyJapaneseQ2, R.string.abbeyJapaneseQ2Note, abbeyJapaneseOptions),
        AbbeyItem(R.string.abbeyJapaneseQ3, R.string.abbeyJapaneseQ3Note, abbeyJapaneseOptions),
        AbbeyItem(R.string.abbeyJapaneseQ4, R.string.abbeyJapaneseQ4Note, abbeyJapaneseOptions),
        AbbeyItem(R.string.abbeyJapaneseQ5, R.string.abbeyJapaneseQ5Note, abbeyJapaneseOptions),
        AbbeyItem(R.string.abbeyJapaneseQ6, R.string.abbeyJapaneseQ6Note, abbeyJapaneseOptions),
    ),
    totalScore = R.string.abbeyJapaneseTotalScore,
    noPain = R.string.abbeyJapaneseNoPain,
    mild = R.string.abbeyJapaneseMild,
    moderate = R.string.abbeyJapaneseModerate,
    severe = R.string.abbeyJapaneseSevere,
)
