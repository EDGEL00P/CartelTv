package com.carteltv.tv.ui.theme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.MaterialTheme

/*
 * The theme composition: the entry point that installs the roles, typography and faces. The design
 * system itself lives in ThemeSemantics.kt (roles), ThemeSpec.kt (constants) and ThemeModifiers.kt
 * (focus executables and surface modifiers); the palettes in SeasonalTheme.kt.
 */

/** True inside ScreenScaffold, which already draws the backdrop, header and navigation bar. */
val LocalInScreenScaffold = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun CartelTheme(content: @Composable () -> Unit) {
    val theme = ThemeManager.current
    // The type hierarchy: the display master carries display/headline/title, the text master carries
    // smaller titles, labels and body; scores and clocks pick the mono face per call site.
    val base = androidx.tv.material3.Typography()
    val slab = ThemeSpec.Font.display
    val face = ThemeSpec.Font.broadcast
    val typography =
        androidx.tv.material3.Typography(
            displayLarge =
                base.displayLarge.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            displayMedium =
                base.displayMedium.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            displaySmall =
                base.displaySmall.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            headlineLarge =
                base.headlineLarge.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            headlineMedium =
                base.headlineMedium.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            headlineSmall =
                base.headlineSmall.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            titleLarge =
                base.titleLarge.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            titleMedium = base.titleMedium.copy(fontFamily = face, fontWeight = FontWeight.SemiBold),
            titleSmall = base.titleSmall.copy(fontFamily = face, fontWeight = FontWeight.SemiBold),
            bodyLarge = base.bodyLarge.copy(fontFamily = ThemeSpec.Font.body),
            bodyMedium = base.bodyMedium.copy(fontFamily = ThemeSpec.Font.body),
            bodySmall = base.bodySmall.copy(fontFamily = ThemeSpec.Font.body),
            labelLarge = base.labelLarge.copy(fontFamily = face, fontWeight = FontWeight.Bold),
            labelMedium = base.labelMedium.copy(fontFamily = face, fontWeight = FontWeight.Bold),
            labelSmall = base.labelSmall.copy(fontFamily = face, fontWeight = FontWeight.Bold),
        )
    MaterialTheme(
        colorScheme = ThemeManager.currentRoles.colorScheme,
        typography = typography,
        // Text with no style of its own would fall back to the platform face; this keeps every screen on the theme face.
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.tv.material3.LocalTextStyle provides
                    androidx.tv.material3.LocalTextStyle.current.merge(
                        androidx.compose.ui.text
                            .TextStyle(fontFamily = ThemeSpec.Font.body),
                    ),
                LocalSeasonalTheme provides theme,
                content = content,
            )
        },
    )
}

/** Stage backdrop: the theme's wallpaper. Screens layer their own artwork over it. */
@Composable
fun CartelBackdrop(
    modifier: Modifier = Modifier,
    photoModifier: Modifier = Modifier,
) {
    if (LocalInScreenScaffold.current) return
    ThemeAmbience(LocalSeasonalTheme.current, modifier.fillMaxSize(), photoModifier = photoModifier)
}
