package com.keiichi.medguidelines.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.keiichi.medguidelines.R
import com.keiichi.medguidelines.data.BmiCumulativeDistribution
import com.keiichi.medguidelines.data.BodySizeSpecs
import com.keiichi.medguidelines.data.BmiPercentile
import com.keiichi.medguidelines.data.BmiReference
import com.keiichi.medguidelines.data.percentileOf
import com.keiichi.medguidelines.data.BodyMassIndexResult
import com.keiichi.medguidelines.data.ObesityClass
import com.keiichi.medguidelines.data.calculateBodyMassIndex
import com.keiichi.medguidelines.data.obesityClassOf
import com.keiichi.medguidelines.ui.component.InputValue
import com.keiichi.medguidelines.ui.component.LabPhotoScanCard
import com.keiichi.medguidelines.ui.component.LabScanItem
import com.keiichi.medguidelines.ui.component.MedGuidelinesCard
import com.keiichi.medguidelines.ui.component.MedGuidelinesFlowRow
import com.keiichi.medguidelines.ui.component.MedGuidelinesScaffold
import com.keiichi.medguidelines.ui.component.ScoreBottomAppBarVariable
import com.keiichi.medguidelines.ui.component.TextAndUrl
import com.keiichi.medguidelines.ui.component.TitleTopAppBar
import java.math.RoundingMode
import java.text.DecimalFormat

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BodyMassIndexScreen(navController: NavController) {
    val focusManager = LocalFocusManager.current
    val height = remember { mutableDoubleStateOf(165.0) }
    val weight = remember { mutableDoubleStateOf(60.0) }
    var isFemale by remember { mutableStateOf(false) }
    val result = calculateBodyMassIndex(height = height.doubleValue, weight = weight.doubleValue)
    // 一番上の分布は端末の地域で決める（日本→日本，それ以外→米国）
    val locale = LocalConfiguration.current.locales[0]
    val references = remember(locale) { BmiReference.orderFor(locale) }

    // アプリの色・文字・形はそのままに，動きだけ Expressive（ばねのような動き）にする
    MaterialExpressiveTheme(motionScheme = MotionScheme.expressive()) {
        MedGuidelinesScaffold(
            topBar = {
                TitleTopAppBar(
                    title = R.string.bmiTitle,
                    navController = navController,
                    references = listOf(
                        TextAndUrl(R.string.bmiObesityClassRef, R.string.bmiObesityClassUrl),
                        TextAndUrl(R.string.bmiDistributionRef, R.string.bmiDistributionUrl),
                        TextAndUrl(R.string.bmiUsDistributionRef, R.string.bmiUsDistributionUrl),
                        TextAndUrl(R.string.bmiUsDataRef, R.string.bmiUsDataUrl)
                    ),
                    helpMessageResId = R.string.bmiHelp
                )
            },
            bottomBar = {
                ScoreBottomAppBarVariable(displayText = bmiSummary(result))
            },
            modifier = Modifier.pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                LabPhotoScanCard(
                    specs = BodySizeSpecs.ALL,
                    items = listOf(
                        LabScanItem(BodySizeSpecs.HEIGHT, stringResource(R.string.bodyHeight), "cm"),
                        LabScanItem(BodySizeSpecs.WEIGHT, stringResource(R.string.bodyWeight), "kg"),
                    ),
                    description = R.string.labScanDescriptionBmi,
                    button = R.string.labScanButtonBmi,
                    unreadableMessage = R.string.labScanUnreadableBmi,
                ) { found ->
                    found[BodySizeSpecs.HEIGHT]?.let { height.doubleValue = it.value }
                    found[BodySizeSpecs.WEIGHT]?.let { weight.doubleValue = it.value }
                }
                SexToggle(isFemale = isFemale, onChange = { isFemale = it })
                MedGuidelinesCard {
                    MedGuidelinesFlowRow {
                        InputValue(
                            label = R.string.bodyHeight,
                            value = height,
                            japaneseUnit = R.string.cm
                        )
                        InputValue(
                            label = R.string.bodyWeight,
                            value = weight,
                            japaneseUnit = R.string.kg
                        )
                    }
                }
                if (result != null) {
                    BmiResultCard(result)
                    references.forEach { reference ->
                        BmiDistributionCard(reference = reference, bmi = result.bmi, isFemale = isFemale)
                    }
                    Text(
                        text = stringResource(R.string.bmiDistributionNote),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

/** 男性・女性を切り替える，つながったトグルボタン（M3 Expressive の ButtonGroup） */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SexToggle(isFemale: Boolean, onChange: (Boolean) -> Unit) {
    val options = listOf(R.string.male to false, R.string.female to true)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        options.forEachIndexed { index, (label, female) ->
            ToggleButton(
                checked = isFemale == female,
                onCheckedChange = { onChange(female) },
                shapes = if (index == 0) {
                    ButtonGroupDefaults.connectedLeadingButtonShapes()
                } else {
                    ButtonGroupDefaults.connectedTrailingButtonShapes()
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(label))
            }
        }
    }
}

@Composable
private fun obesityClassLabel(obesityClass: ObesityClass): String = stringResource(
    when (obesityClass) {
        ObesityClass.UNDERWEIGHT -> R.string.bmiUnderweight
        ObesityClass.NORMAL -> R.string.bmiNormalWeight
        ObesityClass.OBESITY1 -> R.string.bmiObesity1
        ObesityClass.OBESITY2 -> R.string.bmiObesity2
        ObesityClass.OBESITY3 -> R.string.bmiObesity3
        ObesityClass.OBESITY4 -> R.string.bmiObesity4
    }
)

/** 低体重は tertiary，普通体重は primary，肥満は error の色で塗り分ける */
@Composable
private fun obesityClassContainerColor(obesityClass: ObesityClass): Color = when (obesityClass) {
    ObesityClass.UNDERWEIGHT -> MaterialTheme.colorScheme.tertiaryContainer
    ObesityClass.NORMAL -> MaterialTheme.colorScheme.primaryContainer
    else -> MaterialTheme.colorScheme.errorContainer
}

@Composable
private fun onObesityClassContainerColor(obesityClass: ObesityClass): Color = when (obesityClass) {
    ObesityClass.UNDERWEIGHT -> MaterialTheme.colorScheme.onTertiaryContainer
    ObesityClass.NORMAL -> MaterialTheme.colorScheme.onPrimaryContainer
    else -> MaterialTheme.colorScheme.onErrorContainer
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BmiResultCard(result: BodyMassIndexResult) {
    val motion = MaterialTheme.motionScheme
    val badgeColor by animateColorAsState(
        targetValue = obesityClassContainerColor(result.obesityClass),
        animationSpec = motion.defaultEffectsSpec(),
        label = "bmiBadgeColor"
    )
    val onBadgeColor by animateColorAsState(
        targetValue = onObesityClassContainerColor(result.obesityClass),
        animationSpec = motion.defaultEffectsSpec(),
        label = "bmiBadgeTextColor"
    )
    MedGuidelinesCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "BMI",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = onBadgeColor
                    )
                    Text(
                        text = oneDecimal.format(result.bmi),
                        style = MaterialTheme.typography.headlineLargeEmphasized,
                        color = onBadgeColor
                    )
                }
            }
            Spacer(Modifier.size(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = obesityClassLabel(result.obesityClass),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                )
                LabeledValue(
                    label = stringResource(R.string.bmiStandardWeight),
                    value = stringResource(R.string.bmiKgValue, result.standardWeight)
                )
                LabeledValue(
                    label = stringResource(R.string.bmiObesityDegree),
                    value = stringResource(R.string.bmiPercentValue, result.obesityDegree)
                )
                LabeledValue(
                    label = stringResource(R.string.bmiNormalWeightRange),
                    value = stringResource(
                        R.string.bmiKgRange,
                        result.normalWeightLower,
                        result.normalWeightUpper
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LabeledValue(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelMedium)
        Text(text = value, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

@Composable
private fun referenceTitle(reference: BmiReference): String = stringResource(
    when (reference) {
        BmiReference.JAPAN -> R.string.bmiReferenceJapan
        BmiReference.UNITED_STATES -> R.string.bmiReferenceUs
        BmiReference.EUROPE -> R.string.bmiReferenceEurope
    }
)

@Composable
private fun referenceSubtitle(reference: BmiReference, sexLabel: String, isFemale: Boolean): String {
    val n = reference.sampleSize(isFemale) ?: 0
    return when (reference) {
        BmiReference.JAPAN -> stringResource(R.string.bmiReferenceJapanSubtitle, sexLabel, n)
        BmiReference.UNITED_STATES -> stringResource(R.string.bmiReferenceUsSubtitle, sexLabel, n)
        BmiReference.EUROPE -> stringResource(R.string.bmiReferenceEuropeSubtitle, sexLabel)
    }
}

@Composable
private fun percentileText(percentile: BmiPercentile): String = when (percentile) {
    is BmiPercentile.Within -> stringResource(R.string.bmiPercentileRow, percentile.value)
    is BmiPercentile.Below -> stringResource(R.string.bmiPercentileBelow, percentile.value)
    is BmiPercentile.Above -> stringResource(R.string.bmiPercentileAbove, percentile.value)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BmiDistributionCard(reference: BmiReference, bmi: Double, isFemale: Boolean) {
    val distribution = reference.distribution(isFemale)
    val percentile = distribution.percentileOf(bmi)
    val progress = when (percentile) {
        is BmiPercentile.Within -> percentile.value
        is BmiPercentile.Below -> 0.0
        is BmiPercentile.Above -> 100.0
    }
    val motion = MaterialTheme.motionScheme
    val animatedBmi by animateFloatAsState(
        targetValue = bmi.toFloat(),
        animationSpec = motion.defaultSpatialSpec(),
        label = "bmiMarker"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = (progress / 100.0).toFloat(),
        animationSpec = motion.slowEffectsSpec(),
        label = "bmiPercentile"
    )
    val sexLabel = stringResource(if (isFemale) R.string.female else R.string.male)
    val title = referenceTitle(reference)
    val percentileLabel = percentileText(percentile)
    MedGuidelinesCard {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMediumEmphasized
            )
            Text(
                text = referenceSubtitle(reference, sexLabel, isFemale),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            BmiHistogram(
                distribution = distribution,
                markerBmi = animatedBmi,
                bmi = bmi,
                contentDescription = stringResource(
                    R.string.bmiHistogramDescription,
                    title,
                    sexLabel,
                    oneDecimal.format(bmi),
                    percentileLabel
                )
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = percentileLabel,
                style = MaterialTheme.typography.titleLargeEmphasized
            )
            Spacer(Modifier.height(4.dp))
            LinearWavyProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** 分布どうしで横軸をそろえ，見比べられるようにする */
private const val AXIS_MIN = 15f
private const val AXIS_MAX = 50f

/** 分布どうしで縦軸（BMI 1 あたりの割合）もそろえる。日本の女性の最も高い区分（12.8%）が入る高さ */
private const val MAX_DENSITY = 0.13f

/**
 * 累積分布の点と点の間を1本の棒にし，面積が割合になるように高さを決める（幅は区分ごとに違う）。
 * 範囲の分からない両端の区分は，軸の端まで点線の枠で描き，割合を書き添える。
 * 棒は低体重・普通体重・肥満の境界（18.5, 25）で色を塗り分け，入力した BMI を含む棒を濃くする。
 */
@Composable
private fun BmiHistogram(
    distribution: BmiCumulativeDistribution,
    markerBmi: Float,
    bmi: Double,
    contentDescription: String
) {
    val colorScheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colorScheme.onSurfaceVariant)
    val tailLabelStyle = MaterialTheme.typography.labelSmall.copy(color = colorScheme.onSurface)
    val points = distribution.points

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .semantics { this.contentDescription = contentDescription }
    ) {
        val axisLabelHeight = 18.dp.toPx()
        val markerHeadRadius = 5.dp.toPx()
        val plotTop = markerHeadRadius * 2
        val plotBottom = size.height - axisLabelHeight
        val plotHeight = plotBottom - plotTop
        val gap = 1.dp.toPx()

        fun xOf(value: Float): Float =
            ((value - AXIS_MIN) / (AXIS_MAX - AXIS_MIN)).coerceIn(0f, 1f) * size.width

        fun heightOf(share: Double, width: Double): Float =
            ((share / width).toFloat() / MAX_DENSITY * plotHeight).coerceAtMost(plotHeight)

        fun classColor(value: Double): Color = when (obesityClassOf(value)) {
            ObesityClass.UNDERWEIGHT -> colorScheme.tertiary
            ObesityClass.NORMAL -> colorScheme.primary
            else -> colorScheme.error
        }

        // 区分の中を 18.5 と 25 で切って，それぞれの色で塗る
        fun drawBar(lower: Double, upper: Double, barHeight: Float, highlighted: Boolean) {
            val cuts = (listOf(lower) + listOf(18.5, 25.0).filter { it > lower && it < upper } + upper)
            cuts.zipWithNext().forEachIndexed { index, (from, to) ->
                val left = xOf(from.toFloat()) + if (index == 0) gap else 0f
                val right = xOf(to.toFloat()) - if (index == cuts.size - 2) gap else 0f
                if (right <= left) return@forEachIndexed
                val color = classColor((from + to) / 2)
                drawRect(
                    color = if (highlighted) color else color.copy(alpha = 0.35f),
                    topLeft = Offset(left, plotBottom - barHeight),
                    size = Size(right - left, barHeight)
                )
            }
        }

        points.zipWithNext().forEach { (lower, upper) ->
            val share = upper.second - lower.second
            val width = upper.first - lower.first
            drawBar(
                lower = lower.first,
                upper = upper.first,
                barHeight = heightOf(share, width),
                highlighted = bmi >= lower.first && bmi < upper.first
            )
        }

        // 範囲の分からない両端の区分
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
        fun drawOpenTail(from: Float, to: Float, share: Double, highlighted: Boolean) {
            if (share <= 0.0 || to <= from) return
            val left = xOf(from)
            val right = xOf(to)
            val barHeight = heightOf(share, (to - from).toDouble()).coerceAtLeast(2.dp.toPx())
            val color = classColor(((from + to) / 2).toDouble())
            drawRect(
                color = color.copy(alpha = if (highlighted) 0.9f else 0.5f),
                topLeft = Offset(left + gap, plotBottom - barHeight),
                size = Size(right - left - gap * 2, barHeight),
                style = Stroke(width = 1.5.dp.toPx(), pathEffect = dash)
            )
            val label = textMeasurer.measure(percentFormat.format(share * 100) + "%", tailLabelStyle)
            val labelLeft = ((left + right) / 2 - label.size.width / 2f)
                .coerceIn(0f, size.width - label.size.width)
            val labelTop = (plotBottom - barHeight - label.size.height - 2.dp.toPx()).coerceAtLeast(plotTop)
            drawText(label, topLeft = Offset(labelLeft, labelTop))
        }
        val first = points.first()
        val last = points.last()
        drawOpenTail(AXIS_MIN, first.first.toFloat(), distribution.lowerTailShare, bmi < first.first)
        drawOpenTail(last.first.toFloat(), AXIS_MAX, distribution.upperTailShare, bmi >= last.first)

        // 低体重・普通体重・肥満の境界（18.5, 25）
        listOf(18.5f, 25f).forEach { threshold ->
            val x = xOf(threshold)
            drawLine(
                color = colorScheme.outline,
                start = Offset(x, plotTop),
                end = Offset(x, plotBottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            )
        }

        drawLine(
            color = colorScheme.outlineVariant,
            start = Offset(0f, plotBottom),
            end = Offset(size.width, plotBottom),
            strokeWidth = 1.dp.toPx()
        )

        listOf(15, 18.5, 25, 30, 35, 40, 45, 50).forEach { tick ->
            drawAxisLabel(textMeasurer, tick.toString(), xOf(tick.toFloat()), plotBottom, labelStyle)
        }

        val markerX = xOf(markerBmi)
        drawLine(
            color = colorScheme.onSurface,
            start = Offset(markerX, plotTop),
            end = Offset(markerX, plotBottom),
            strokeWidth = 2.5.dp.toPx()
        )
        drawCircle(
            color = colorScheme.onSurface,
            radius = markerHeadRadius,
            center = Offset(markerX, markerHeadRadius)
        )
    }
}

private fun DrawScope.drawAxisLabel(
    textMeasurer: TextMeasurer,
    text: String,
    x: Float,
    top: Float,
    style: TextStyle
) {
    val layout = textMeasurer.measure(text, style)
    val left = (x - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
    drawText(layout, topLeft = Offset(left, top + 2.dp.toPx()))
}

/** "BMI 22.0  普通体重\n標準体重 59.9 kg" の形式 */
@Composable
private fun bmiSummary(result: BodyMassIndexResult?) = buildAnnotatedString {
    append("BMI ")
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
        append(result?.let { oneDecimal.format(it.bmi) } ?: "–")
    }
    if (result != null) {
        withStyle(SpanStyle(fontSize = 0.6.em)) {
            // 「肥満（2度）」のように分類名が括弧を含むので，さらに括弧ではくくらない
            append("  ")
            append(obesityClassLabel(result.obesityClass))
        }
    }
    append("\n")
    append(stringResource(R.string.bmiStandardWeightShort))
    append(" ")
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
        append(result?.let { oneDecimal.format(it.standardWeight) } ?: "–")
    }
    withStyle(SpanStyle(fontSize = 0.6.em)) {
        append(" kg")
    }
}

private val oneDecimal = DecimalFormat("0.0").apply { roundingMode = RoundingMode.HALF_UP }

private val percentFormat = DecimalFormat("0.#")

@Preview
@Composable
fun BodyMassIndexScreenPreview() {
    BodyMassIndexScreen(navController = NavController(LocalContext.current))
}
