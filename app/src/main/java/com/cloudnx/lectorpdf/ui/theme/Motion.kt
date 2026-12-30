package com.cloudnx.lectorpdf.ui.theme

import android.animation.ValueAnimator
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

val LocalReduceMotion = staticCompositionLocalOf { false }

internal fun systemReducesMotion(): Boolean = runCatching {
    !ValueAnimator.areAnimatorsEnabled()
}.getOrDefault(false)

/**
 * Motion helpers backed strictly by `MaterialTheme.motionScheme` (`MotionScheme.expressive()`),
 * honoring the system reduced-motion setting without hardcoded durations.
 */
object LectorMotion {
    @Composable
    fun <T> fastSpatial(): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.fastSpatialSpec()

    @Composable
    fun <T> defaultSpatial(): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.defaultSpatialSpec()

    @Composable
    fun <T> slowSpatial(): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.slowSpatialSpec()

    @Composable
    fun <T> fastEffects(): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.fastEffectsSpec()

    @Composable
    fun <T> defaultEffects(): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.defaultEffectsSpec()

    @Composable
    fun toolbarEnter(): EnterTransition {
        if (LocalReduceMotion.current) return EnterTransition.None
        val effects: FiniteAnimationSpec<Float> = MaterialTheme.motionScheme.fastEffectsSpec()
        val spatial: FiniteAnimationSpec<IntOffset> = MaterialTheme.motionScheme.fastSpatialSpec()
        return fadeIn(effects) + slideInVertically(spatial) { it / 4 }
    }

    @Composable
    fun toolbarExit(): ExitTransition {
        if (LocalReduceMotion.current) return ExitTransition.None
        val effects: FiniteAnimationSpec<Float> = MaterialTheme.motionScheme.fastEffectsSpec()
        val spatial: FiniteAnimationSpec<IntOffset> = MaterialTheme.motionScheme.fastSpatialSpec()
        return fadeOut(effects) + slideOutVertically(spatial) { it / 4 }
    }

    @Composable
    fun expandEnter(): EnterTransition {
        if (LocalReduceMotion.current) return EnterTransition.None
        val effects: FiniteAnimationSpec<Float> = MaterialTheme.motionScheme.fastEffectsSpec()
        val spatial: FiniteAnimationSpec<IntSize> = MaterialTheme.motionScheme.defaultSpatialSpec()
        return fadeIn(effects) + expandVertically(spatial)
    }

    @Composable
    fun collapseExit(): ExitTransition {
        if (LocalReduceMotion.current) return ExitTransition.None
        val effects: FiniteAnimationSpec<Float> = MaterialTheme.motionScheme.fastEffectsSpec()
        val spatial: FiniteAnimationSpec<IntSize> = MaterialTheme.motionScheme.defaultSpatialSpec()
        return fadeOut(effects) + shrinkVertically(spatial)
    }
}
