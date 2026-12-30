package com.cloudnx.lectorpdf.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.cloudnx.lectorpdf.Accent
import com.cloudnx.lectorpdf.Appearance

@Composable
fun LectorTheme(
    appearance: Appearance,
    accent: Accent,
    textScale: Float = 1f,
    reduceMotion: Boolean = systemReducesMotion(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val colorScheme = lectorColorScheme(appearance, accent, systemDark, context)
    val density = LocalDensity.current

    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * textScale),
        LocalReduceMotion provides reduceMotion
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = LectorShapes.Scale,
            typography = LectorTypography,
            content = content
        )
    }
}
