package com.cloudnx.lectorpdf.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight

private val DefaultTypography = Typography()

/**
 * Material 3 Expressive typography scale with emphasized styles for headings,
 * section labels, and primary actions.
 */
val LectorTypography = Typography(
    displayLarge = DefaultTypography.displayLarge,
    displayMedium = DefaultTypography.displayMedium,
    displaySmall = DefaultTypography.displaySmall,
    headlineLarge = DefaultTypography.headlineLarge,
    headlineMedium = DefaultTypography.headlineMedium,
    headlineSmall = DefaultTypography.headlineSmall,
    titleLarge = DefaultTypography.titleLarge,
    titleMedium = DefaultTypography.titleMedium,
    titleSmall = DefaultTypography.titleSmall,
    bodyLarge = DefaultTypography.bodyLarge,
    bodyMedium = DefaultTypography.bodyMedium,
    bodySmall = DefaultTypography.bodySmall,
    labelLarge = DefaultTypography.labelLarge,
    labelMedium = DefaultTypography.labelMedium,
    labelSmall = DefaultTypography.labelSmall,
    displayLargeEmphasized = DefaultTypography.displayLargeEmphasized.copy(fontWeight = FontWeight.Bold),
    displayMediumEmphasized = DefaultTypography.displayMediumEmphasized.copy(fontWeight = FontWeight.Bold),
    displaySmallEmphasized = DefaultTypography.displaySmallEmphasized.copy(fontWeight = FontWeight.Bold),
    headlineLargeEmphasized = DefaultTypography.headlineLargeEmphasized.copy(fontWeight = FontWeight.Bold),
    headlineMediumEmphasized = DefaultTypography.headlineMediumEmphasized.copy(fontWeight = FontWeight.Bold),
    headlineSmallEmphasized = DefaultTypography.headlineSmallEmphasized.copy(fontWeight = FontWeight.Bold),
    titleLargeEmphasized = DefaultTypography.titleLargeEmphasized.copy(fontWeight = FontWeight.Bold),
    titleMediumEmphasized = DefaultTypography.titleMediumEmphasized.copy(fontWeight = FontWeight.SemiBold),
    titleSmallEmphasized = DefaultTypography.titleSmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
    bodyLargeEmphasized = DefaultTypography.bodyLargeEmphasized.copy(fontWeight = FontWeight.Medium),
    bodyMediumEmphasized = DefaultTypography.bodyMediumEmphasized.copy(fontWeight = FontWeight.Medium),
    bodySmallEmphasized = DefaultTypography.bodySmallEmphasized.copy(fontWeight = FontWeight.Medium),
    labelLargeEmphasized = DefaultTypography.labelLargeEmphasized.copy(fontWeight = FontWeight.Bold),
    labelMediumEmphasized = DefaultTypography.labelMediumEmphasized.copy(fontWeight = FontWeight.SemiBold),
    labelSmallEmphasized = DefaultTypography.labelSmallEmphasized.copy(fontWeight = FontWeight.SemiBold)
)
