package app.readylytics.health.feature.dashboard

import androidx.compose.runtime.Composable
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.InsightType
import app.readylytics.health.core.scoring.domain.insights.InsightParams
import java.time.LocalDate

/** What the dashboard reports back to its ViewModel. Navigation is in [DashboardNavigationCallbacks]. */
data class DashboardActions(
    val onPreviousDay: () -> Unit = {},
    val onNextDay: () -> Unit = {},
    val onDateSelected: (LocalDate) -> Unit = {},
    val onToggleCardManagement: () -> Unit = {},
    val onCancelCardManagement: () -> Unit = {},
    val onCardVisibilityChanged: (CardId, Boolean) -> Unit = { _, _ -> },
    val onReorderCards: (List<CardConfiguration>) -> Unit = {},
    val onResetToDefaults: () -> Unit = {},
    val onCardDisplayModeChanged: (CardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
    val onDismissInsight: (InsightType) -> Unit = {},
    val onRestoreInsights: () -> Unit = {},
    val onOpenInsight: (InsightParams) -> Unit = {},
    val onCopySetupPrompt: () -> Unit = {},
    val onCopyDailyPrompt: () -> Unit = {},
)

data class DashboardNavigationCallbacks(
    val onNavigateToSleep: () -> Unit = {},
    val onNavigateToWorkouts: () -> Unit = {},
    val onNavigateToRhr: () -> Unit = {},
    val onNavigateToSteps: () -> Unit = {},
    val onNavigateToHeartRate: () -> Unit = {},
    val onNavigateToHrv: () -> Unit = {},
    val onNavigateToWeight: () -> Unit = {},
    val onNavigateToBodyFat: () -> Unit = {},
    val onNavigateToBloodPressure: () -> Unit = {},
    val onNavigateToVitals: () -> Unit = {},
    val onNavigateToCardioFitness: () -> Unit = {},
    val onWorkoutClick: (String) -> Unit = {},
    // Bundled here — rather than as standalone parameters on the composables that already
    // accept `navigationCallbacks: DashboardNavigationCallbacks` unchanged — so that adding an
    // app-owned card slot never grows those already-long parameter lists. Not "navigation" in
    // the strict sense, but the same "app-supplied dashboard wiring" bundle onWorkoutClick above
    // already lives in.
    val workoutRecommendationCard: @Composable (DashboardUiState, (String) -> Unit) -> Unit = { _, _ -> },
    val cardTitleOverrides: Map<CardId, String> = emptyMap(),
)

/** Slot for the insights card, which another feature owns: state, editing, dismiss, restore, open. */
typealias InsightsCardSlot =
    @Composable (DashboardUiState, Boolean, (InsightType) -> Unit, () -> Unit, (InsightParams) -> Unit) -> Unit
