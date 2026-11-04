package com.keiichi.medguidelines.ui.component

// Inside your ScoreBottomAppBar.kt (or wherever it's defined)

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding // Ensure this is imported
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun ScoreBottomAppBarVariable(
    displayText: AnnotatedString,
    fontSize: TextUnit = 30.sp,
    modifier: Modifier = Modifier,
    paddingValues: Dp = 16.dp, // Default padding around the text
    inlineContent: Map<String, InlineTextContent> = emptyMap(),
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    // Define the style for measurement (should match your Text composable's style)
    val textStyle = TextStyle(
        fontSize = fontSize,
        lineHeight = 1.2.em,
        // Add other style attributes if they affect height:
        // fontFamily = ..., fontWeight = ..., lineHeight = ...
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        //shadowElevation = 8.dp, // Add elevation to make it look like a bar
        color = MaterialTheme.colorScheme.surface // Use a theme color
    ) {
        // Use BoxWithConstraints to get the available width for text measurement
        BoxWithConstraints(
            //modifier = modifier.fillMaxWidth()
        ) { // The modifier here sets up the context for maxWidth
            // ResultBottomAppBar内のBottomAppBarの左右paddingも引かないと，実際の折り返しより行数を少なく見積もる
            val appBarPadding = BottomAppBarDefaults.ContentPadding
            val horizontalPaddingPx = with(density) {
                (paddingValues * 2 +
                    appBarPadding.calculateStartPadding(layoutDirection) +
                    appBarPadding.calculateEndPadding(layoutDirection)).toPx()
            }
            val availableWidthPx =
                constraints.maxWidth - ceil(horizontalPaddingPx).toInt() // maxWidth from BoxWithConstraints in pixels

            val textLayoutResult: TextLayoutResult =
                remember(displayText, textStyle, density, availableWidthPx) {
                    textMeasurer.measure(
                        text = displayText,
                        style = textStyle,
                        constraints = Constraints(maxWidth = availableWidthPx) // Use the actual available width
                    )
                }

            val textHeight = with(density) { textLayoutResult.size.height.toDp() }
            val barHeight = textHeight + (paddingValues * 2) // 上下1つずつのパディングに戻す

            ResultBottomAppBar(
                barHeight = barHeight, // 引数で高さを直接渡す
            ) {
                Text(
                    text = displayText,
                    fontSize = fontSize,
                    style = textStyle, // Apply the same style
                    textAlign = TextAlign.Center,
                    inlineContent = inlineContent,
                    modifier = Modifier
                        .padding(horizontal = paddingValues) // Horizontal padding for text
                        .fillMaxWidth()
                )
            }
        }
    }
}

@Preview
@Composable
fun ScoreBottomAppBarVariablePreview() {
    ScoreBottomAppBarVariable(
        displayText = AnnotatedString("Mild aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa \n bbbbbbbbbbbbbb \n")
    )
}