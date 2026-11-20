package com.keiichi.medguidelines.data

import com.keiichi.medguidelines.R

// modRDOS-4 (GRAP): Wong RX et al. Palliat Med Rep 2021;2(1):9-14.
// Table 3. Points include halves (1.5, 2.5), so each option stores
// "half-points" (points x 2) as its Int score; divide the total by 2.

val modRdos4Grunting = listOf(
    LabelAndScore(labelResId = R.string.modRdos4GruntingAbsent, score = 0),
    LabelAndScore(labelResId = R.string.modRdos4GruntingPresent, score = 3),
)

val modRdos4RespiratoryRate = listOf(
    LabelAndScore(labelResId = R.string.modRdos4Rr18OrLess, score = 0),
    LabelAndScore(labelResId = R.string.modRdos4RrOver18, score = 4),
    LabelAndScore(labelResId = R.string.modRdos4Rr30OrMore, score = 5),
)

val modRdos4AccessoryMuscle = listOf(
    LabelAndScore(labelResId = R.string.modRdos4AccessoryNone, score = 0),
    LabelAndScore(labelResId = R.string.modRdos4AccessorySlight, score = 4),
    LabelAndScore(labelResId = R.string.modRdos4AccessoryPronounced, score = 8),
)

val modRdos4ParadoxicalBreathing = listOf(
    LabelAndScore(labelResId = R.string.modRdos4ParadoxicalAbsent, score = 0),
    LabelAndScore(labelResId = R.string.modRdos4ParadoxicalPresent, score = 2),
)
