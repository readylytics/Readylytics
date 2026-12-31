package app.readylytics.health.ui.scaffold

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import app.readylytics.health.core.ui.navigation.ScreenTransitions
import app.readylytics.health.ui.navigation.AppDestination
import app.readylytics.health.ui.navigation.TabDestination

internal fun isDetailDestination(destination: NavDestination): Boolean =
    destination.hasRoute(AppDestination.WorkoutDetail::class) ||
        destination.hasRoute(AppDestination.StepDetail::class) ||
        destination.hasRoute(AppDestination.HeartRateDetail::class) ||
        destination.hasRoute(AppDestination.WeightDetail::class) ||
        destination.hasRoute(AppDestination.BodyFatDetail::class) ||
        destination.hasRoute(AppDestination.BloodPressureDetail::class) ||
        destination.hasRoute(AppDestination.CardioFitnessDetail::class) ||
        destination.hasRoute(AppDestination.About::class) ||
        destination.hasRoute(AppDestination.SyncProgress::class)

internal fun ScreenTransitions.enterTransition(
    scope: AnimatedContentTransitionScope<NavBackStackEntry>,
): EnterTransition {
    val initialIndex = getTabIndex(scope.initialState.destination)
    val targetIndex = getTabIndex(scope.targetState.destination)
    val isEnteringDetail = isDetailDestination(scope.targetState.destination)

    val direction =
        if (isEnteringDetail || targetIndex > initialIndex) SlideDirection.Start else SlideDirection.End
    return scope.slideIn(direction)
}

internal fun ScreenTransitions.exitTransition(
    scope: AnimatedContentTransitionScope<NavBackStackEntry>,
): ExitTransition {
    val initialIndex = getTabIndex(scope.initialState.destination)
    val targetIndex = getTabIndex(scope.targetState.destination)
    val isLeavingDetail = isDetailDestination(scope.initialState.destination)
    val isEnteringDetail = isDetailDestination(scope.targetState.destination)

    val direction =
        if (!isLeavingDetail && (isEnteringDetail || targetIndex > initialIndex)) {
            SlideDirection.Start
        } else {
            SlideDirection.End
        }
    return scope.slideOut(direction)
}

internal fun getTabIndex(destination: NavDestination?): Int =
    when {
        destination == null -> -1
        TabDestination.all.indexOfFirst { tab -> destination.hasRoute(tab::class) } != -1 ->
            TabDestination.all.indexOfFirst { tab -> destination.hasRoute(tab::class) }
        destination.hasRoute(AppDestination.WorkoutDetail::class) -> 3
        destination.hasRoute(AppDestination.StepDetail::class) ||
            destination.hasRoute(AppDestination.HeartRateDetail::class) ||
            destination.hasRoute(AppDestination.WeightDetail::class) ||
            destination.hasRoute(AppDestination.BodyFatDetail::class) ||
            destination.hasRoute(AppDestination.BloodPressureDetail::class) ||
            destination.hasRoute(AppDestination.CardioFitnessDetail::class) -> 0
        destination.hasRoute(AppDestination.About::class) -> 4
        else -> -1
    }
