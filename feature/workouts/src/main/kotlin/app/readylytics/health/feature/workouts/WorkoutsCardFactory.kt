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
import app.readylytics.health.core.ui.components.metriccard.toDashboardMode
import app.readylytics.health.core.ui.components.metriccard.toUniversalMode
import app.readylytics.health.core.ui.R as CoreUiR

private const val MIN_VISIBLE_STRAIN_INCREASE = 0.005f

fun buildWorkoutsCardDataMap(
    uiState: WorkoutsUiState,
    isEditing: Boolean,
    onWorkoutsCardDisplayModeChanged: (CardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
): Map<CardId, @Composable (CardConfiguration) -> Unit> =
    mapOf(
        CardId.STRAIN_RATIO to strainRatioCardContent(uiState, isEditing, onWorkoutsCardDisplayModeChanged),
        CardId.READINESS to readinessCardContent(uiState, isEditing, onWorkoutsCardDisplayModeChanged),
        // Always the weekly breakdown card: RAS on Workouts is pinned to VALUE and ignores
        // global/per-card display modes (see DashboardCardCatalog.workoutsSpec).
        CardId.RAS_DAILY to {
            RasWeeklyCard(
                dailyBreakdown = uiState.rasDailyBreakdown,
                totalRas = uiState.latestMetrics?.rasRounded,
            )
        },
    )

private fun strainRatioCardContent(
    uiState: WorkoutsUiState,
    isEditing: Boolean,
    onWorkoutsCardDisplayModeChanged: (CardId, DashboardCardDisplayMode) -> Unit,
): @Composable (CardConfiguration) -> Unit =
    { configuration ->
        val spec = DashboardCardCatalog.spec(CardId.STRAIN_RATIO)
        if (spec != null) {
            val strainRatio = uiState.latestMetrics?.strainRatioRaw
            val strainStatus = strainRatio?.strainRatioStatus() ?: MetricStatus.CALIBRATING
            val requestedMode = DashboardCardCatalog.requestedMode(configuration)
            val strainDelta = strainDeltaText(uiState.todayStrainIncrease)
            UniversalWorkoutMetricCard(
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
                mode = requestedMode.toUniversalMode(),
                supportedModes = spec.supportedModes.map { it.toUniversalMode() },
                isEditing = isEditing,
                onModeSelected = { mode ->
                    onWorkoutsCardDisplayModeChanged(CardId.STRAIN_RATIO, mode.toDashboardMode())
                },
            )
        }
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
    isEditing: Boolean,
    onWorkoutsCardDisplayModeChanged: (CardId, DashboardCardDisplayMode) -> Unit,
): @Composable (CardConfiguration) -> Unit =
    { configuration ->
        val spec = DashboardCardCatalog.spec(CardId.READINESS)
        if (spec != null) {
            val readinessVal = uiState.latestMetrics?.readinessRounded?.toFloat()
            val readinessStatus = readinessStatus(readinessVal)
            val requestedMode = DashboardCardCatalog.requestedMode(configuration)
            val readinessDelta =
                formatRoundedScoreDelta(
                    currentRounded = uiState.latestMetrics?.readinessRounded,
                    previousRounded = uiState.yesterdayReadiness?.toInt(),
                ).resolveOrNull()
            UniversalWorkoutMetricCard(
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
                mode = requestedMode.toUniversalMode(),
                supportedModes = spec.supportedModes.map { it.toUniversalMode() },
                isEditing = isEditing,
                onModeSelected = { mode -> onWorkoutsCardDisplayModeChanged(CardId.READINESS, mode.toDashboardMode()) },
            )
        }
    }

private fun readinessStatus(readiness: Float?): MetricStatus =
    when {
        readiness == null -> MetricStatus.CALIBRATING
        readiness >= 85f -> MetricStatus.OPTIMAL
        readiness >= 60f -> MetricStatus.NEUTRAL
        readiness >= 40f -> MetricStatus.WARNING
        else -> MetricStatus.POOR
    }
