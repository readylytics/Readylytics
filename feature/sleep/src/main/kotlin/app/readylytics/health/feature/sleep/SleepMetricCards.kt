package app.readylytics.health.feature.sleep

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.deepSleepStatus
import app.readylytics.health.core.model.domain.model.efficiencyStatus
import app.readylytics.health.core.model.domain.model.remSleepStatus
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardId
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import app.readylytics.health.core.ui.common.DateFormatUtils
import app.readylytics.health.core.ui.components.metriccard.ScaleMetricCard
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
internal fun CircadianConsistencyCard(
    circadianResult: CircadianConsistencyResult,
    config: SleepMetricCardConfiguration,
    isEditing: Boolean,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
) {
    val scoreText = buildCircadianScoreText(circadianResult)
    val windowText = buildCircadianWindowText(circadianResult)
    val thresholdMinutes = getCircadianThresholdMinutes(circadianResult)
    val tooltipText =
        stringResource(CoreUiR.string.tooltip_circadian_score, thresholdMinutes)

    ScaleMetricCard(
        title = stringResource(CoreUiR.string.label_circadian_consistency),
        valueText = scoreText,
        secondaryText = windowText,
        status = circadianCardStatus(circadianResult),
        tooltip = tooltipText,
        rawValue = getCircadianRawScore(circadianResult),
        maxValue = 100f,
        usesDeltaPill = false,
        modeState = metricCardModeState(config, isEditing, onDisplayModeChanged),
    )
}

@Composable
internal fun SleepEfficiencyCard(
    session: SleepSessionData?,
    config: SleepMetricCardConfiguration,
    isEditing: Boolean,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
) {
    ScaleMetricCard(
        title = stringResource(CoreUiR.string.card_title_sleep_efficiency),
        valueText = buildEfficiencyText(session),
        secondaryText = stringResource(CoreUiR.string.card_goal_sleep_efficiency),
        status = session?.efficiencyStatus() ?: MetricStatus.NO_DATA,
        tooltip = stringResource(CoreUiR.string.card_tooltip_sleep_efficiency),
        rawValue = session?.efficiency,
        maxValue = 100f,
        usesDeltaPill = false,
        modeState = metricCardModeState(config, isEditing, onDisplayModeChanged),
    )
}

@Composable
internal fun DeepSleepCard(
    uiState: SleepUiState,
    config: SleepMetricCardConfiguration,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
) {
    ScaleMetricCard(
        title = stringResource(R.string.card_title_deep_sleep),
        valueText = buildDeepSleepText(uiState.latestMetrics),
        secondaryText = stringResource(R.string.card_target_deep_sleep),
        status = uiState.latestSummary?.deepSleepStatus() ?: MetricStatus.NO_DATA,
        tooltip = stringResource(R.string.tooltip_deep_sleep),
        rawValue = uiState.latestSummary?.deepSleepPercent,
        maxValue = 100f,
        usesDeltaPill = false,
        modeState = metricCardModeState(config, uiState.isManagingSleepMetricCards, onDisplayModeChanged),
    )
}

@Composable
internal fun RemSleepCard(
    uiState: SleepUiState,
    config: SleepMetricCardConfiguration,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
) {
    ScaleMetricCard(
        title = stringResource(R.string.card_title_rem_sleep),
        valueText = buildRemSleepText(uiState.latestMetrics),
        secondaryText = stringResource(R.string.card_target_rem_sleep),
        status = uiState.latestSummary?.remSleepStatus() ?: MetricStatus.NO_DATA,
        tooltip = stringResource(R.string.tooltip_rem_sleep),
        rawValue = uiState.latestSummary?.remSleepPercent,
        maxValue = 100f,
        usesDeltaPill = false,
        modeState = metricCardModeState(config, uiState.isManagingSleepMetricCards, onDisplayModeChanged),
    )
}

@Composable
internal fun NapDurationCard(metrics: DailyMetrics?) {
    ScaleMetricCard(
        title = stringResource(R.string.card_title_nap_duration),
        valueText = metrics?.napDurationDisplay ?: DateFormatUtils.formatSleepDuration(0),
        status = MetricStatus.NEUTRAL,
        tooltip = stringResource(R.string.tooltip_nap_duration),
    )
}

@Composable
internal fun NapCountCard(metrics: DailyMetrics?) {
    ScaleMetricCard(
        title = stringResource(R.string.card_title_nap_count),
        valueText = buildNapCountText(metrics),
        status = MetricStatus.NEUTRAL,
        tooltip = stringResource(R.string.tooltip_nap_count),
    )
}
