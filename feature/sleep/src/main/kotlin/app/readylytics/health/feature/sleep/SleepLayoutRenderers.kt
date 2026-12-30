package app.readylytics.health.feature.sleep

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardId
import app.readylytics.health.core.model.domain.sleep.SleepTopCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepTopCardId
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import app.readylytics.health.core.ui.components.metriccard.toDashboardMode

/** Full-width top cards (architecture bar, stages timeline, HR/HRV charts). The two gauges pair up. */
val SLEEP_TOP_CARD_FULL_WIDTH_IDS: Set<SleepTopCardId> =
    setOf(
        SleepTopCardId.SLEEP_BREAKDOWN_BAR,
        SleepTopCardId.SLEEP_STAGES_TIMELINE,
        SleepTopCardId.SLEEP_HR_CHART,
        SleepTopCardId.SLEEP_HRV_CHART,
    )

@Composable
fun rememberSleepTopCardDataMap(
    uiState: SleepUiState,
    singleSessionVisual: SleepSessionData?,
    onDisplayModeChanged: (SleepTopCardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
): Map<SleepTopCardId, @Composable (SleepTopCardConfiguration) -> Unit> =
    remember(uiState, singleSessionVisual) {
        buildSleepTopCardDataMap(uiState, singleSessionVisual, onDisplayModeChanged)
    }

/** Pure builder — unit-testable without composition. */
fun buildSleepTopCardDataMap(
    uiState: SleepUiState,
    singleSessionVisual: SleepSessionData?,
    onDisplayModeChanged: (SleepTopCardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
): Map<SleepTopCardId, @Composable (SleepTopCardConfiguration) -> Unit> =
    mapOf(
        SleepTopCardId.SLEEP_SCORE to { config -> SleepScoreTopCard(uiState, config, onDisplayModeChanged) },
        SleepTopCardId.SLEEP_DURATION_GAUGE to { config ->
            SleepDurationTopCard(uiState, config, onDisplayModeChanged)
        },
        SleepTopCardId.SLEEP_BREAKDOWN_BAR to { SleepBreakdownTopCard(uiState, singleSessionVisual) },
        SleepTopCardId.SLEEP_STAGES_TIMELINE to { SleepStagesTopCard(uiState, singleSessionVisual) },
        SleepTopCardId.SLEEP_HR_CHART to { SleepHrTopCard(uiState, singleSessionVisual) },
        SleepTopCardId.SLEEP_HRV_CHART to { SleepHrvTopCard(uiState, singleSessionVisual) },
    )

@Composable
fun rememberSleepMetricCardDataMap(
    uiState: SleepUiState,
    circadianResult: CircadianConsistencyResult,
    singleSessionVisual: SleepSessionData?,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
): Map<SleepMetricCardId, @Composable (SleepMetricCardConfiguration) -> Unit> =
    remember(uiState, circadianResult, singleSessionVisual) {
        buildSleepMetricCardDataMap(uiState, circadianResult, singleSessionVisual, onDisplayModeChanged)
    }

/** Pure builder — unit-testable without composition. */
fun buildSleepMetricCardDataMap(
    uiState: SleepUiState,
    circadianResult: CircadianConsistencyResult,
    singleSessionVisual: SleepSessionData?,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
): Map<SleepMetricCardId, @Composable (SleepMetricCardConfiguration) -> Unit> {
    val isEditing = uiState.isManagingSleepMetricCards
    return mapOf(
        SleepMetricCardId.CIRCADIAN_CONSISTENCY to
            { config -> CircadianConsistencyCard(circadianResult, config, isEditing, onDisplayModeChanged) },
        SleepMetricCardId.SLEEP_EFFICIENCY to
            { config -> SleepEfficiencyCard(singleSessionVisual, config, isEditing, onDisplayModeChanged) },
        SleepMetricCardId.DEEP_SLEEP to { config -> DeepSleepCard(uiState, config, onDisplayModeChanged) },
        SleepMetricCardId.REM_SLEEP to { config -> RemSleepCard(uiState, config, onDisplayModeChanged) },
        SleepMetricCardId.NAP_DURATION to { NapDurationCard(uiState.latestMetrics) },
        SleepMetricCardId.NAP_COUNT to { NapCountCard(uiState.latestMetrics) },
        SleepMetricCardId.SLEEP_HR to
            { config ->
                SleepHrCard(
                    uiState = uiState,
                    configuration = config,
                    onModeSelected = { mode -> onDisplayModeChanged(config.cardId, mode.toDashboardMode()) },
                )
            },
    )
}
