// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/ui/Theme.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
//
// WHAT IS THIS FILE?
//   The app's look: its colors and its typeface. Every screen takes them
//   from here, so they are the same everywhere.
//
// WHY DOES IT MATTER?
//   The colors were chosen and measured so that text can be read by people
//   with low vision (WCAG 2.2 level AA, see docs/GLOSSARY.md). The table
//   below records each measurement. Changing a color without measuring
//   again can quietly break that.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app would not build, because every screen file uses these names.
//
// NEVER CHANGE WITHOUT REVIEW:
//   Any color in RadioColors. Follow docs/ACCESSIBILITY.md, section
//   "Checking contrast", first.
// ============================================================================
package org.washtenaw.sheriff.radio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.washtenaw.sheriff.radio.R

/**
 * One dark palette for every tablet (it ignores the system light/dark setting so the
 * contrast below is what everyone sees). Ratios are WCAG 2.2 contrast against the
 * darkest/lightest background each color is used on:
 *
 *   Text      #E8EEF4   10.3:1 on Selected, 13.8:1 on Surface   (AAA)
 *   Muted     #A3B1BF    5.5:1 on Selected,  7.4:1 on Surface   (AA, AAA on Surface)
 *   Accent    #F2B544    6.6:1 on Selected,  8.8:1 on Surface   (AA/AAA)
 *   OnAccent  #1A1300   10.1:1 on Accent                        (AAA)
 *   Error     #FF9B8A    5.9:1 on Selected,  7.9:1 on Surface   (AA/AAA)
 *   Outline   #7A8C9E    3.5:1 on Selected,  4.7:1 on Surface   (non-text 3:1, SC 1.4.11)
 *   Station tile colors: white initials 5.8:1 or better
 *
 * Re-run the check in docs/ACCESSIBILITY.md before changing any of these.
 */
object RadioColors {
    val Background = Color(0xFF0F1720)
    val Rail = Color(0xFF131C26)
    val Surface = Color(0xFF18222D)
    val Selected = Color(0xFF23384D)
    val Text = Color(0xFFE8EEF4)
    val Muted = Color(0xFFA3B1BF)
    val Accent = Color(0xFFF2B544)
    val OnAccent = Color(0xFF1A1300)
    val Outline = Color(0xFF7A8C9E)
    val Divider = Color(0xFF223040) // decorative separators only
    val Error = Color(0xFFFF9B8A)
    val Tiles = listOf(
        Color(0xFF2F5D8A), Color(0xFF7A4A2E), Color(0xFF3C6E4F),
        Color(0xFF6B3F72), Color(0xFF806016), Color(0xFF2E6E73),
    )
}

// WHAT: The typeface, Atkinson Hyperlegible, in regular and bold.
// WHY:  It was designed by the Braille Institute so that letters that look alike (such as
//       I, l and 1) are easy to tell apart. Its license is in FONT-LICENSE-OFL.txt.
val Atkinson = FontFamily(
    Font(R.font.atkinson_regular, FontWeight.Normal),
    Font(R.font.atkinson_bold, FontWeight.Bold),
)

// WHAT: Hands our colors to the screen library (Material 3) under the names it expects, so
//       its ready-made buttons and sliders use them too.
private val Scheme = darkColorScheme(
    primary = RadioColors.Accent,
    onPrimary = RadioColors.OnAccent,
    primaryContainer = RadioColors.Selected,
    onPrimaryContainer = RadioColors.Text,
    secondaryContainer = RadioColors.Selected,
    onSecondaryContainer = RadioColors.Text,
    background = RadioColors.Background,
    onBackground = RadioColors.Text,
    surface = RadioColors.Surface,
    onSurface = RadioColors.Text,
    onSurfaceVariant = RadioColors.Muted,
    surfaceVariant = RadioColors.Surface,
    surfaceContainerHigh = RadioColors.Surface,
    outline = RadioColors.Outline,
    outlineVariant = RadioColors.Divider,
    error = RadioColors.Error,
)

// WHAT: A copy of a text style with our typeface in place of the default one.
private fun TextStyle.atkinson() = copy(fontFamily = Atkinson)

// WHAT: The screen library's standard set of text sizes, used as the starting point.
private val Base = Typography()

// WHAT: Every standard text size, switched to our typeface.
private val RadioTypography = Typography(
    displayLarge = Base.displayLarge.atkinson(),
    displayMedium = Base.displayMedium.atkinson(),
    displaySmall = Base.displaySmall.atkinson(),
    headlineLarge = Base.headlineLarge.atkinson(),
    headlineMedium = Base.headlineMedium.atkinson(),
    headlineSmall = Base.headlineSmall.atkinson(),
    titleLarge = Base.titleLarge.atkinson(),
    titleMedium = Base.titleMedium.atkinson(),
    titleSmall = Base.titleSmall.atkinson(),
    bodyLarge = Base.bodyLarge.atkinson(),
    bodyMedium = Base.bodyMedium.atkinson(),
    bodySmall = Base.bodySmall.atkinson(),
    labelLarge = Base.labelLarge.atkinson(),
    labelMedium = Base.labelMedium.atkinson(),
    labelSmall = Base.labelSmall.atkinson(),
)

// WHAT: Wraps a screen so everything inside it uses the colors and typeface above.
@Composable
fun RadioTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = RadioTypography, content = content)
}
