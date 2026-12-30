package com.cloudnx.lectorpdf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import com.cloudnx.lectorpdf.ui.theme.isDarkAppearance
import com.cloudnx.lectorpdf.ui.theme.staticLectorColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class ThemeContrastTest {

    private fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = foreground.luminance()
        val l2 = background.luminance()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun allStaticSchemesMeetWcagAAContrast() {
        val appearances = listOf(Appearance.LIGHT, Appearance.DARK, Appearance.AMOLED, Appearance.SEPIA)
        val accents = listOf(Accent.BLUE, Accent.GREEN, Accent.PURPLE, Accent.ORANGE)
        val minRatio = 4.5f

        for (appearance in appearances) {
            for (accent in accents) {
                val scheme = staticLectorColorScheme(appearance, accent)
                val pairs = listOf(
                    "onPrimary/primary" to (scheme.onPrimary to scheme.primary),
                    "onPrimaryContainer/primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
                    "onSecondary/secondary" to (scheme.onSecondary to scheme.secondary),
                    "onSecondaryContainer/secondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
                    "onTertiary/tertiary" to (scheme.onTertiary to scheme.tertiary),
                    "onTertiaryContainer/tertiaryContainer" to (scheme.onTertiaryContainer to scheme.tertiaryContainer),
                    "onBackground/background" to (scheme.onBackground to scheme.background),
                    "onSurface/surface" to (scheme.onSurface to scheme.surface),
                    "onSurfaceVariant/surface" to (scheme.onSurfaceVariant to scheme.surface),
                    "onSurfaceVariant/surfaceContainer" to (scheme.onSurfaceVariant to scheme.surfaceContainer),
                    "onSurfaceVariant/surfaceContainerHigh" to (scheme.onSurfaceVariant to scheme.surfaceContainerHigh),
                    "onError/error" to (scheme.onError to scheme.error),
                    "onErrorContainer/errorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
                    "inverseOnSurface/inverseSurface" to (scheme.inverseOnSurface to scheme.inverseSurface)
                )
                for ((label, colors) in pairs) {
                    val ratio = contrastRatio(colors.first, colors.second)
                    assertTrue(
                        "$appearance/$accent $label contrast was %.2f (< %.1f)".format(ratio, minRatio),
                        ratio >= minRatio
                    )
                }
            }
        }
    }

    @Test
    fun amoledUsesPureBlackBackgroundAndSurface() {
        val scheme = staticLectorColorScheme(Appearance.AMOLED, Accent.BLUE)
        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.surfaceContainerLowest)
        assertTrue(isDarkAppearance(Appearance.AMOLED, systemDark = false))
    }

    @Test
    fun sepiaIsLightAndWarm() {
        assertFalse(isDarkAppearance(Appearance.SEPIA, systemDark = true))
        val scheme = staticLectorColorScheme(Appearance.SEPIA, Accent.BLUE)
        assertTrue(scheme.background.red > scheme.background.green)
        assertTrue(scheme.background.green > scheme.background.blue)
    }

    @Test
    fun systemAppearanceFollowsDeviceDarkFlag() {
        assertFalse(isDarkAppearance(Appearance.SYSTEM, systemDark = false))
        assertTrue(isDarkAppearance(Appearance.SYSTEM, systemDark = true))
    }

    @Test
    fun spacingTokensFollow4DpGridAndTouchTargetMinimum() {
        val gridValues = listOf(
            LectorSpacing.xs,
            LectorSpacing.sm,
            LectorSpacing.md,
            LectorSpacing.lg,
            LectorSpacing.xl,
            LectorSpacing.xxl,
            LectorSpacing.xxxl,
            LectorSpacing.minTouchTarget,
            LectorSpacing.iconSize,
            LectorSpacing.iconSizeSm,
            LectorSpacing.iconBadgeSize,
            LectorSpacing.navClearance
        )
        for (value in gridValues) {
            assertEquals("Expected $value to be a multiple of 4.dp", 0f, value.value % 4f, 0.001f)
        }
        assertTrue(LectorSpacing.minTouchTarget >= 48.dp)
    }
}
