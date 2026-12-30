package com.cloudnx.lectorpdf.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.cloudnx.lectorpdf.Accent
import com.cloudnx.lectorpdf.Appearance

private data class AccentRoles(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val inversePrimary: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color
)

private fun accentRoles(accent: Accent, dark: Boolean): AccentRoles = when (accent) {
    Accent.GREEN -> if (dark) AccentRoles(
        primary = Color(0xFF9CD6A4),
        onPrimary = Color(0xFF003915),
        primaryContainer = Color(0xFF1C5129),
        onPrimaryContainer = Color(0xFFB7F3BF),
        inversePrimary = Color(0xFF2D6A3B),
        secondary = Color(0xFFB7CCB6),
        onSecondary = Color(0xFF233425),
        secondaryContainer = Color(0xFF394B3B),
        onSecondaryContainer = Color(0xFFD3E8D1),
        tertiary = Color(0xFFA2CEDB),
        onTertiary = Color(0xFF013640),
        tertiaryContainer = Color(0xFF204D57),
        onTertiaryContainer = Color(0xFFBEEAF7)
    ) else AccentRoles(
        primary = Color(0xFF2B683A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFB7F3BF),
        onPrimaryContainer = Color(0xFF0B3D1A),
        inversePrimary = Color(0xFF9CD6A4),
        secondary = Color(0xFF516351),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD3E8D1),
        onSecondaryContainer = Color(0xFF1B301E),
        tertiary = Color(0xFF39656F),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFBEEAF7),
        onTertiaryContainer = Color(0xFF0A3640)
    )

    Accent.PURPLE -> if (dark) AccentRoles(
        primary = Color(0xFFD0BCFF),
        onPrimary = Color(0xFF35206A),
        primaryContainer = Color(0xFF4C3882),
        onPrimaryContainer = Color(0xFFE9DDFF),
        inversePrimary = Color(0xFF64509C),
        secondary = Color(0xFFCCC2DB),
        onSecondary = Color(0xFF332D41),
        secondaryContainer = Color(0xFF4A4458),
        onSecondaryContainer = Color(0xFFE8DEF8),
        tertiary = Color(0xFFEFB8C8),
        onTertiary = Color(0xFF4A2532),
        tertiaryContainer = Color(0xFF633B48),
        onTertiaryContainer = Color(0xFFFFD8E4)
    ) else AccentRoles(
        primary = Color(0xFF624E9A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFE9DDFF),
        onPrimaryContainer = Color(0xFF2B185F),
        inversePrimary = Color(0xFFD0BCFF),
        secondary = Color(0xFF625B71),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE8DEF8),
        onSecondaryContainer = Color(0xFF261E35),
        tertiary = Color(0xFF7D5260),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFD8E4),
        onTertiaryContainer = Color(0xFF3B1A26)
    )

    Accent.ORANGE -> if (dark) AccentRoles(
        primary = Color(0xFFFFB68B),
        onPrimary = Color(0xFF522300),
        primaryContainer = Color(0xFF72350A),
        onPrimaryContainer = Color(0xFFFFDBC7),
        inversePrimary = Color(0xFF8F4C1E),
        secondary = Color(0xFFE4BFA9),
        onSecondary = Color(0xFF422B1C),
        secondaryContainer = Color(0xFF5B4131),
        onSecondaryContainer = Color(0xFFFFDBC7),
        tertiary = Color(0xFFCFC88F),
        onTertiary = Color(0xFF353107),
        tertiaryContainer = Color(0xFF4C481C),
        onTertiaryContainer = Color(0xFFECE4A9)
    ) else AccentRoles(
        primary = Color(0xFF8D4A1C),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFFDBC7),
        onPrimaryContainer = Color(0xFF461D00),
        inversePrimary = Color(0xFFFFB68B),
        secondary = Color(0xFF755846),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFFFDBC7),
        onSecondaryContainer = Color(0xFF3A2315),
        tertiary = Color(0xFF646032),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFECE4A9),
        onTertiaryContainer = Color(0xFF2D2905)
    )

    else -> if (dark) AccentRoles(
        primary = Color(0xFFA8C7FA),
        onPrimary = Color(0xFF0A305F),
        primaryContainer = Color(0xFF234777),
        onPrimaryContainer = Color(0xFFD6E3FF),
        inversePrimary = Color(0xFF3B5F91),
        secondary = Color(0xFFBEC6DC),
        onSecondary = Color(0xFF283141),
        secondaryContainer = Color(0xFF3E4759),
        onSecondaryContainer = Color(0xFFDAE2F9),
        tertiary = Color(0xFFDDBCE0),
        onTertiary = Color(0xFF3F2844),
        tertiaryContainer = Color(0xFF573E5C),
        onTertiaryContainer = Color(0xFFFAD8FD)
    ) else AccentRoles(
        primary = Color(0xFF335B96),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD6E3FF),
        onPrimaryContainer = Color(0xFF0C2D5C),
        inversePrimary = Color(0xFFA8C7FA),
        secondary = Color(0xFF555F71),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDAE2F9),
        onSecondaryContainer = Color(0xFF1F2A3B),
        tertiary = Color(0xFF6F5675),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFAD8FD),
        onTertiaryContainer = Color(0xFF351F3A)
    )
}

private fun baseColorScheme(appearance: Appearance, dark: Boolean): ColorScheme = when {
    appearance == Appearance.AMOLED -> darkColorScheme(
        background = Color(0xFF000000),
        onBackground = Color(0xFFF1F0F4),
        surface = Color(0xFF000000),
        onSurface = Color(0xFFF1F0F4),
        surfaceVariant = Color(0xFF202127),
        onSurfaceVariant = Color(0xFFC4C6D0),
        surfaceContainerLowest = Color(0xFF000000),
        surfaceContainerLow = Color(0xFF0B0B0E),
        surfaceContainer = Color(0xFF121317),
        surfaceContainerHigh = Color(0xFF1A1B20),
        surfaceContainerHighest = Color(0xFF25262C),
        inverseSurface = Color(0xFFE3E2E6),
        inverseOnSurface = Color(0xFF1A1B1F),
        outline = Color(0xFF8E9099),
        outlineVariant = Color(0xFF363740),
        scrim = Color(0xFF000000),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6)
    )

    dark -> darkColorScheme(
        background = Color(0xFF111318),
        onBackground = Color(0xFFE2E2E9),
        surface = Color(0xFF111318),
        onSurface = Color(0xFFE2E2E9),
        surfaceVariant = Color(0xFF43474E),
        onSurfaceVariant = Color(0xFFC4C6D0),
        surfaceContainerLowest = Color(0xFF0C0E13),
        surfaceContainerLow = Color(0xFF191C20),
        surfaceContainer = Color(0xFF1D2024),
        surfaceContainerHigh = Color(0xFF282A2F),
        surfaceContainerHighest = Color(0xFF33353A),
        inverseSurface = Color(0xFFE2E2E9),
        inverseOnSurface = Color(0xFF2E3036),
        outline = Color(0xFF8E9099),
        outlineVariant = Color(0xFF43474E),
        scrim = Color(0xFF000000),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6)
    )

    appearance == Appearance.SEPIA -> lightColorScheme(
        background = Color(0xFFF6ECDC),
        onBackground = Color(0xFF2D2318),
        surface = Color(0xFFFBF3E6),
        onSurface = Color(0xFF2D2318),
        surfaceVariant = Color(0xFFE8DAC4),
        onSurfaceVariant = Color(0xFF564838),
        surfaceContainerLowest = Color(0xFFFFFAF1),
        surfaceContainerLow = Color(0xFFF8EEDF),
        surfaceContainer = Color(0xFFF2E6D3),
        surfaceContainerHigh = Color(0xFFEBDCC6),
        surfaceContainerHighest = Color(0xFFE4D3BA),
        inverseSurface = Color(0xFF392F24),
        inverseOnSurface = Color(0xFFFBF1E2),
        outline = Color(0xFF7B6B58),
        outlineVariant = Color(0xFFD2C1A9),
        scrim = Color(0xFF000000),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

    else -> lightColorScheme(
        background = Color(0xFFF8F9FC),
        onBackground = Color(0xFF191C20),
        surface = Color(0xFFF8F9FC),
        onSurface = Color(0xFF191C20),
        surfaceVariant = Color(0xFFE0E2EC),
        onSurfaceVariant = Color(0xFF43474E),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF2F3F8),
        surfaceContainer = Color(0xFFECEEF4),
        surfaceContainerHigh = Color(0xFFE6E8EE),
        surfaceContainerHighest = Color(0xFFE0E2E9),
        inverseSurface = Color(0xFF2E3036),
        inverseOnSurface = Color(0xFFF0F0F7),
        outline = Color(0xFF74777F),
        outlineVariant = Color(0xFFC4C6D0),
        scrim = Color(0xFF000000),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )
}

/**
 * Pure color scheme builder (no Android Context required), testable directly on JVM
 * for all static combinations of [Appearance] and [Accent].
 */
internal fun staticLectorColorScheme(
    appearance: Appearance,
    accent: Accent,
    systemDark: Boolean = false
): ColorScheme {
    val dark = isDarkAppearance(appearance, systemDark)
    val base = baseColorScheme(appearance, dark)
    val roles = accentRoles(accent, dark)
    return base.copy(
        primary = roles.primary,
        onPrimary = roles.onPrimary,
        primaryContainer = roles.primaryContainer,
        onPrimaryContainer = roles.onPrimaryContainer,
        inversePrimary = roles.inversePrimary,
        secondary = roles.secondary,
        onSecondary = roles.onSecondary,
        secondaryContainer = roles.secondaryContainer,
        onSecondaryContainer = roles.onSecondaryContainer,
        tertiary = roles.tertiary,
        onTertiary = roles.onTertiary,
        tertiaryContainer = roles.tertiaryContainer,
        onTertiaryContainer = roles.onTertiaryContainer,
        surfaceTint = roles.primary
    )
}

internal fun isDarkAppearance(appearance: Appearance, systemDark: Boolean): Boolean =
    appearance == Appearance.DARK ||
        appearance == Appearance.AMOLED ||
        (appearance == Appearance.SYSTEM && systemDark)

internal fun lectorColorScheme(
    appearance: Appearance,
    accent: Accent,
    systemDark: Boolean,
    context: Context
): ColorScheme {
    val dark = isDarkAppearance(appearance, systemDark)
    if (accent == Accent.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dynamic = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        if (appearance == Appearance.AMOLED || appearance == Appearance.SEPIA) {
            val base = baseColorScheme(appearance, dark)
            return base.copy(
                primary = dynamic.primary,
                onPrimary = dynamic.onPrimary,
                primaryContainer = dynamic.primaryContainer,
                onPrimaryContainer = dynamic.onPrimaryContainer,
                inversePrimary = dynamic.inversePrimary,
                secondary = dynamic.secondary,
                onSecondary = dynamic.onSecondary,
                secondaryContainer = dynamic.secondaryContainer,
                onSecondaryContainer = dynamic.onSecondaryContainer,
                tertiary = dynamic.tertiary,
                onTertiary = dynamic.onTertiary,
                tertiaryContainer = dynamic.tertiaryContainer,
                onTertiaryContainer = dynamic.onTertiaryContainer,
                surfaceTint = dynamic.primary
            )
        }
        return dynamic
    }
    return staticLectorColorScheme(appearance, accent, systemDark)
}
