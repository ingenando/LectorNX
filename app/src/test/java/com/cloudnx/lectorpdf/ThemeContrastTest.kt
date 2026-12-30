package com.cloudnx.lectorpdf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import com.cloudnx.lectorpdf.ui.theme.isDarkAppearance
import com.cloudnx.lectorpdf.ui.theme.staticLectorColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
        val configs = listOf(
            Triple(Appearance.LIGHT, false, "LIGHT"),
            Triple(Appearance.DARK, false, "DARK"),
            Triple(Appearance.DARK, true, "DARK+AMOLED")
        )
        val accents = listOf(Accent.BLUE, Accent.GREEN, Accent.PURPLE, Accent.ORANGE)
        val minRatio = 4.5f

        for ((appearance, amoled, tag) in configs) {
            for (accent in accents) {
                val scheme = staticLectorColorScheme(appearance, accent, amoled = amoled)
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
                        "$tag/$accent $label contrast was %.2f (< %.1f)".format(ratio, minRatio),
                        ratio >= minRatio
                    )
                }
            }
        }
    }

    @Test
    fun amoledOnlyAppliesInDarkMode() {
        val darkAmoled = staticLectorColorScheme(Appearance.DARK, Accent.BLUE, amoled = true)
        assertEquals(Color.Black, darkAmoled.background)
        assertEquals(Color.Black, darkAmoled.surface)
        assertEquals(Color.Black, darkAmoled.surfaceContainerLowest)

        val lightWithAmoledFlag = staticLectorColorScheme(Appearance.LIGHT, Accent.BLUE, amoled = true)
        assertNotEquals(Color.Black, lightWithAmoledFlag.background)
        assertTrue(lightWithAmoledFlag.background.luminance() > 0.8f)

        val systemDarkAmoled = staticLectorColorScheme(Appearance.SYSTEM, Accent.BLUE, amoled = true, systemDark = true)
        assertEquals(Color.Black, systemDarkAmoled.background)

        val systemLightAmoled = staticLectorColorScheme(Appearance.SYSTEM, Accent.BLUE, amoled = true, systemDark = false)
        assertNotEquals(Color.Black, systemLightAmoled.background)
    }

    @Test
    fun systemAppearanceFollowsDeviceDarkFlag() {
        assertFalse(isDarkAppearance(Appearance.SYSTEM, systemDark = false))
        assertTrue(isDarkAppearance(Appearance.SYSTEM, systemDark = true))
        assertFalse(isDarkAppearance(Appearance.LIGHT, systemDark = true))
        assertTrue(isDarkAppearance(Appearance.DARK, systemDark = false))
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
