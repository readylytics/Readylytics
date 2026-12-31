package app.readylytics.health.core.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntOffset

private const val PREDICTIVE_POP_SCALE = 0.9f

/**
 * How screens replace each other in every nav host. Movement uses the theme's spatial springs, which
 * may bounce a little; fades use its effects springs, which never do.
 */
@Immutable
class ScreenTransitions(
    motionScheme: MotionScheme,
) {
    private val slide = motionScheme.defaultSpatialSpec<IntOffset>()
    private val scale = motionScheme.defaultSpatialSpec<Float>()
    private val fade = motionScheme.defaultEffectsSpec<Float>()

    fun AnimatedContentTransitionScope<*>.slideIn(direction: SlideDirection): EnterTransition =
        fadeIn(fade) + slideIntoContainer(direction, slide)

    fun AnimatedContentTransitionScope<*>.slideOut(direction: SlideDirection): ExitTransition =
        fadeOut(fade) + slideOutOfContainer(direction, slide)

    fun predictivePopEnter(): EnterTransition = scaleIn(scale, initialScale = PREDICTIVE_POP_SCALE) + fadeIn(fade)

    fun predictivePopExit(): ExitTransition = scaleOut(scale, targetScale = PREDICTIVE_POP_SCALE) + fadeOut(fade)
}

@Composable
fun rememberScreenTransitions(): ScreenTransitions {
    val motionScheme = MaterialTheme.motionScheme
    return remember(motionScheme) { ScreenTransitions(motionScheme) }
}
