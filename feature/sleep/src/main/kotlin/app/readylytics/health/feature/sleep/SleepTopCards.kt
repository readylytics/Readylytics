package app.readylytics.health.feature.sleep

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.scoreStatus
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.sleep.SleepCardCatalog
import app.readylytics.health.core.model.domain.sleep.SleepTopCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepTopCardId
import app.readylytics.health.core.ui.common.DateFormatUtils
import app.readylytics.health.core.ui.common.DeltaDirection
import app.readylytics.health.core.ui.common.ScoreDialSkeleton
import app.readylytics.health.core.ui.common.SkeletonCard
import app.readylytics.health.core.ui.common.assessDeltaOutcome
import app.readylytics.health.core.ui.common.formatRoundedScoreDelta
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.TrendCard
import app.readylytics.health.core.ui.components.metriccard.toDashboardMode
import app.readylytics.health.core.ui.components.metriccard.toUniversalMode
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
internal fun SleepScoreTopCard(
    uiState: SleepUiState,
    config: SleepTopCardConfiguration,
    onDisplayModeChanged: (SleepTopCardId, DashboardCardDisplayMode) -> Unit,
) {
    if (uiState.isLoading) {
        ScoreDialSkeleton()
    } else {
        SleepMetricCard(
            title = stringResource(R.string.sleep_score_gauge_title),
            rawValue = uiState.latestSummary?.sleepScore,
            status = uiState.latestSummary?.sleepScore.scoreStatus(),
            valueText =
                uiState.latestMetrics?.sleepScoreRounded?.toString()
                    ?: stringResource(CoreUiR.string.metric_value_unavailable),
            deltaText =
                formatRoundedScoreDelta(
                    currentRounded = uiState.latestMetrics?.sleepScoreRounded,
                    previousRounded = uiState.yesterdaySleepScoreRounded,
                ).resolveOrNull(),
            deltaOutcome =
                assessDeltaOutcome(
                    currentRounded = uiState.latestMetrics?.sleepScoreRounded,
                    previousRounded = uiState.yesterdaySleepScoreRounded,
                    direction = DeltaDirection.HIGHER_IS_BETTER,
                ),
            tooltip = stringResource(CoreUiR.string.tooltip_sleep_score),
            supportedModes = supportedModes(SleepCardCatalog.topCardSpec(config.cardId)),
            requestedMode = SleepCardCatalog.requestedTopCardMode(config).toUniversalMode(),
            isEditing = uiState.isManagingSleepTopCards,
            onModeSelected = { mode ->
                onDisplayModeChanged(config.cardId, mode.toDashboardMode())
            },
        )
    }
}

@Composable
internal fun SleepDurationTopCard(
    uiState: SleepUiState,
    config: SleepTopCardConfiguration,
    onDisplayModeChanged: (SleepTopCardId, DashboardCardDisplayMode) -> Unit,
) {
    if (uiState.isLoading) {
        ScoreDialSkeleton()
    } else {
        val sleepTimeGaugeData = uiState.sleepTimeGaugeData
        val goalText =
            DateFormatUtils.formatSleepDuration(
                (uiState.goalSleepHours * 60f).toInt().coerceAtLeast(0),
            )
        SleepMetricCard(
            title = stringResource(R.string.sleep_time_gauge_title),
            rawValue = sleepTimeGaugeData.progress,
            valueText = sleepTimeGaugeData.gaugeValueText,
            unitText = sleepTimeGaugeData.gaugeUnitText,
            maxScore = 1f,
            status = sleepTimeGaugeData.status,
            deltaText = sleepTimeGaugeData.deltaText.resolveOrNull(),
            supportedModes = supportedModes(SleepCardCatalog.topCardSpec(config.cardId)),
            requestedMode = SleepCardCatalog.requestedTopCardMode(config).toUniversalMode(),
            isEditing = uiState.isManagingSleepTopCards,
            onModeSelected = { mode ->
                onDisplayModeChanged(config.cardId, mode.toDashboardMode())
            },
            tooltip = stringResource(CoreUiR.string.tooltip_sleep_duration, goalText),
        )
    }
}

@Composable
internal fun SleepBreakdownTopCard(
    uiState: SleepUiState,
    session: SleepSessionData?,
) {
    if (uiState.isLoading) {
        SkeletonCard(height = 120.dp)
    } else {
        TrendCard(title = stringResource(R.string.sleep_breakdown_title)) {
            SleepArchitectureBar(
                session = session,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun SleepStagesTopCard(
    uiState: SleepUiState,
    session: SleepSessionData?,
) {
    if (uiState.isLoading) {
        SkeletonCard(height = 260.dp)
    } else {
        TrendCard(title = stringResource(R.string.sleep_timeline_title)) {
            SleepStagesChart(
                session = session,
                stageTimeline = uiState.stageTimeline,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun SleepHrTopCard(
    uiState: SleepUiState,
    session: SleepSessionData?,
) {
    if (uiState.isLoading) {
        SkeletonCard(height = 260.dp)
    } else {
        TrendCard(title = stringResource(R.string.sleep_hr_chart_title)) {
            SleepHrChart(
                session = session,
                samples = uiState.sleepHrSamples,
                modifier = Modifier.fillMaxWidth(),
                resolution = uiState.sleepHrResolution,
            )
        }
    }
}

@Composable
internal fun SleepHrvTopCard(
    uiState: SleepUiState,
    session: SleepSessionData?,
) {
    if (uiState.isLoading) {
        SkeletonCard(height = 260.dp)
    } else {
        TrendCard(title = stringResource(R.string.sleep_hrv_chart_title)) {
            SleepHrvChart(
                session = session,
                samples = uiState.sleepHrvSamples,
                avgHrv = uiState.latestSummary?.nocturnalHrv?.toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
