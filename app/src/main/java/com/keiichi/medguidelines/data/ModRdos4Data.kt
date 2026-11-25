package com.keiichi.medguidelines.data

import com.keiichi.medguidelines.R

// modRDOS-4 (GRAP): Wong RX et al. Palliat Med Rep 2021;2(1):9-14.
// Japanese version: Hirahara S et al. 2023;4(4):9-15 (doi:10.34458/jahcm.4.4_9).
// 2.5 points for a rate >=30 follows the equation in Wong et al.; Table 3 in both
// papers prints ">30".
// Table 3. Points include halves (1.5, 2.5), so each option stores
// "half-points" (points x 2) as its Int score; divide the total by 2.
// scoreText holds the actual points shown inside the radio button.

val modRdos4Grunting = listOf(
    LabelAndScore(labelResId = R.string.modRdos4GruntingAbsent, score = 0, scoreText = "0"),
    LabelAndScore(labelResId = R.string.modRdos4GruntingPresent, score = 3, scoreText = "1.5"),
)

val modRdos4RespiratoryRate = listOf(
    LabelAndScore(labelResId = R.string.modRdos4Rr18OrLess, score = 0, scoreText = "0"),
    LabelAndScore(labelResId = R.string.modRdos4RrOver18, score = 4, scoreText = "2"),
    LabelAndScore(labelResId = R.string.modRdos4Rr30OrMore, score = 5, scoreText = "2.5"),
)

val modRdos4AccessoryMuscle = listOf(
    LabelAndScore(labelResId = R.string.modRdos4AccessoryNone, score = 0, scoreText = "0"),
    LabelAndScore(labelResId = R.string.modRdos4AccessorySlight, score = 4, scoreText = "2"),
    LabelAndScore(labelResId = R.string.modRdos4AccessoryPronounced, score = 8, scoreText = "4"),
)

val modRdos4ParadoxicalBreathing = listOf(
    LabelAndScore(labelResId = R.string.modRdos4ParadoxicalAbsent, score = 0, scoreText = "0"),
    LabelAndScore(labelResId = R.string.modRdos4ParadoxicalPresent, score = 2, scoreText = "1"),
)
