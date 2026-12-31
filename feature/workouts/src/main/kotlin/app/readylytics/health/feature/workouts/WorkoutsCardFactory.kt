package app.readylytics.health.feature.workouts

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardCatalog
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.display.MetricFormatter
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.strainRatioStatus
import app.readylytics.health.core.ui.common.DeltaDirection
import app.readylytics.health.core.ui.common.assessDeltaOutcome
import app.readylytics.health.core.ui.common.formatRoundedScoreDelta
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.metriccard.CardModeState
import app.readylytics.health.core.ui.components.metriccard.ScaleMetricCard
import app.readylytics.health.core.ui.components.metriccard.cardModeState
import app.readylytics.health.core.ui.R as CoreUiR

private typealias WorkoutsModeState = (CardConfiguration) -> CardModeState

private const val MIN_VISIBLE_STRAIN_INCREASE = 0.005f

fun buildWorkoutsCardDataMap(
    uiState: WorkoutsUiState,
    isEditing: Boolean,
    onWorkoutsCardDisplayModeChanged: (CardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
): Map<CardId, @Composable (CardConfiguration) -> Unit> {
    val modeState: WorkoutsModeState = { configuration ->
        cardModeState(
            spec = DashboardCardCatalog.workoutsSpec(configuration.cardId),
            requested = DashboardCardCatalog.workoutsRequestedMode(configuration),
            isEditing = isEditing,
            history = uiState.cardHistories[configuration.cardId],
            onModeSelected = { onWorkoutsCardDisplayModeChanged(configuration.cardId, it) },
        )
    }
    return mapOf(
        CardId.STRAIN_RATIO to strainRatioCardContent(uiState, modeState),
        CardId.READINESS to readinessCardContent(uiState, modeState),
        // Always the weekly breakdown card: RAS on Workouts is pinned to VALUE and ignores
        // global/per-card display modes (see DashboardCardCatalog.workoutsSpec).
        CardId.RAS_DAILY to {
            RasWeeklyCard(
                dailyBreakdown = uiState.rasDailyBreakdown,
                totalRas = uiState.latestMetrics?.rasRounded,
            )
        },
    )
}

private fun strainRatioCardContent(
    uiState: WorkoutsUiState,
    modeState: WorkoutsModeState,
): @Composable (CardConfiguration) -> Unit =
    { configuration ->
        val strainRatio = uiState.latestMetrics?.strainRatioRaw
        val strainStatus = strainRatio?.strainRatioStatus() ?: MetricStatus.CALIBRATING
        val strainDelta = strainDeltaText(uiState.todayStrainIncrease)
        ScaleMetricCard(
            title = stringResource(CardId.STRAIN_RATIO.displayNameResId),
            rawValue = strainRatio,
            maxValue = 2.0f,
            valueText =
                uiState.latestMetrics?.strainRatioDisplay ?: stringResource(
                    CoreUiR.string.metric_value_unavailable,
                ),
            unitText = "",
            status = strainStatus,
            secondaryText = strainDelta,
            tooltip = stringResource(CoreUiR.string.tooltip_strain_ratio),
            modeState = modeState(configuration),
        )
    }

@Composable
private fun strainDeltaText(increase: Float?): String? =
    when {
        increase == null -> null
        increase > MIN_VISIBLE_STRAIN_INCREASE ->
            stringResource(
                CoreUiR.string.delta_up_format,
                stringResource(CoreUiR.string.delta_up),
                MetricFormatter.formatStrain(increase),
            )
        else -> stringResource(CoreUiR.string.delta_no_change)
    }

private fun readinessCardContent(
    uiState: WorkoutsUiState,
    modeState: WorkoutsModeState,
): @Composable (CardConfiguration) -> Unit =
    { configuration ->
        val readinessVal = uiState.latestMetrics?.readinessRounded?.toFloat()
        val readinessStatus = readinessStatus(readinessVal)
        val readinessDelta =
            formatRoundedScoreDelta(
                currentRounded = uiState.latestMetrics?.readinessRounded,
                previousRounded = uiState.yesterdayReadiness?.toInt(),
            ).resolveOrNull()
        ScaleMetricCard(
            title = stringResource(CardId.READINESS.displayNameResId),
            rawValue = readinessVal,
            maxValue = 100f,
            valueText =
                uiState.latestMetrics?.readinessRounded?.toString()
                    ?: stringResource(CoreUiR.string.metric_value_unavailable),
            unitText = "",
            status = readinessStatus,
            secondaryText = readinessDelta,
            deltaOutcome =
                assessDeltaOutcome(
                    currentRounded = uiState.latestMetrics?.readinessRounded,
                    previousRounded = uiState.yesterdayReadiness?.toInt(),
                    direction = DeltaDirection.HIGHER_IS_BETTER,
                ),
            tooltip = stringResource(CoreUiR.string.tooltip_readiness),
            modeState = modeState(configuration),
        )
    }

private fun readinessStatus(readiness: Float?): MetricStatus =
    when {
        readiness == null -> MetricStatus.CALIBRATING
        readiness >= 85f -> MetricStatus.OPTIMAL
        readiness >= 60f -> MetricStatus.NEUTRAL
        readiness >= 40f -> MetricStatus.WARNING
        else -> MetricStatus.POOR
    }
