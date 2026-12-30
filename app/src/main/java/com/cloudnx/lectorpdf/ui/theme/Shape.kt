package com.cloudnx.lectorpdf.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Single canonical Material 3 Expressive shape scale for Lector NX.
 * All screen surfaces must reference `MaterialTheme.shapes.*` or [LectorShapes.Pill]
 * rather than inline `RoundedCornerShape(...)` instances.
 */
object LectorShapes {
    val Pill = CircleShape

    val Scale = Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(24.dp),
        largeIncreased = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(32.dp),
        extraLargeIncreased = RoundedCornerShape(36.dp),
        extraExtraLarge = RoundedCornerShape(48.dp)
    )
}
