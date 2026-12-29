@file:OptIn(ExperimentalTextApi::class)

package com.taskmind.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.taskmind.R

/**
 * Inter, the RJ typeface, as one small variable file (Latin letters only; a
 * Hindi name falls back to the phone's own font by itself). Its licence is in
 * `assets/licenses`.
 */
private fun inter(weight: FontWeight) = Font(
    R.font.inter,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private val Inter = FontFamily(
    inter(FontWeight.Normal),
    inter(FontWeight.Medium),
    inter(FontWeight.SemiBold),
    inter(FontWeight.Bold),
)

private val centred = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private fun style(size: Float, weight: FontWeight, line: Double, tracking: Double) = TextStyle(
    fontFamily = Inter,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.em,
    letterSpacing = tracking.em,
    lineHeightStyle = centred,
)

/**
 * The RJ type scale at the size the person chose ([RjText]). Everything is in
 * sp, so the phone's own text-size setting still works on top.
 */
fun typography(t: RjText) = Typography(
    displayLarge = style(38 * t.heads, FontWeight.Bold, 1.1, -0.036),
    displayMedium = style(38 * t.heads, FontWeight.Bold, 1.1, -0.036),
    displaySmall = style(38 * t.heads, FontWeight.Bold, 1.1, -0.036),
    headlineLarge = style(32 * t.heads, FontWeight.Bold, 1.12, -0.036),
    headlineMedium = style(26 * t.heads, FontWeight.Bold, 1.18, -0.028),
    headlineSmall = style(22 * t.heads, FontWeight.Bold, 1.25, -0.02),

    titleLarge = style(22 * t.heads, FontWeight.Bold, 1.25, -0.02),
    titleMedium = style(18 * t.heads, FontWeight.SemiBold, 1.35, -0.02),
    titleSmall = style(t.small, FontWeight.SemiBold, 1.4, 0.0),

    bodyLarge = style(t.body, FontWeight.Normal, 1.4, -0.011),
    bodyMedium = style(t.body, FontWeight.Normal, 1.4, -0.011),
    bodySmall = style(t.small, FontWeight.Normal, 1.4, 0.0),

    labelLarge = style(t.body, FontWeight.SemiBold, 1.2, -0.011),
    labelMedium = style(t.small, FontWeight.SemiBold, 1.3, 0.0),
    labelSmall = style(t.small, FontWeight.SemiBold, 1.3, 0.0),
)
