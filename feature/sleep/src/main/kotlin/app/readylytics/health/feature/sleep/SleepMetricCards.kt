package app.readylytics.health.feature.sleep

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.deepSleepStatus
import app.readylytics.health.core.model.domain.model.efficiencyStatus
import app.readylytics.health.core.model.domain.model.remSleepStatus
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.sleep.SleepCardCatalog
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardId
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import app.readylytics.health.core.ui.common.DateFormatUtils
import app.readylytics.health.core.ui.common.DeltaOutcome
import app.readylytics.health.core.ui.components.metriccard.UniversalCardDisplayMode
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricCard
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricCardSpec
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricScalePreparer
import app.readylytics.health.core.ui.components.metriccard.toDashboardMode
import app.readylytics.health.core.ui.components.metriccard.toUniversalMode
import app.readylytics.health.core.ui.R as CoreUiR

private val VALUE_ONLY_MODES = listOf(UniversalCardDisplayMode.VALUE)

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

    SleepMetricCard(
        title = stringResource(CoreUiR.string.label_circadian_consistency),
        valueText = scoreText,
        secondaryText = windowText,
        status = circadianCardStatus(circadianResult),
        tooltip = tooltipText,
        rawValue = getCircadianRawScore(circadianResult),
        maxScore = 100f,
        supportedModes = supportedModes(SleepCardCatalog.metricCardSpec(config.cardId)),
        requestedMode = SleepCardCatalog.requestedMetricCardMode(config).toUniversalMode(),
        isEditing = isEditing,
        onModeSelected = { mode ->
            onDisplayModeChanged(config.cardId, mode.toDashboardMode())
        },
    )
}

@Composable
internal fun SleepEfficiencyCard(
    session: SleepSessionData?,
    config: SleepMetricCardConfiguration,
    isEditing: Boolean,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
) {
    SleepMetricCard(
        title = stringResource(CoreUiR.string.card_title_sleep_efficiency),
        valueText = buildEfficiencyText(session),
        secondaryText = stringResource(CoreUiR.string.card_goal_sleep_efficiency),
        status = session?.efficiencyStatus() ?: MetricStatus.NO_DATA,
        tooltip = stringResource(CoreUiR.string.card_tooltip_sleep_efficiency),
        rawValue = session?.efficiency,
        maxScore = 100f,
        supportedModes = supportedModes(SleepCardCatalog.metricCardSpec(config.cardId)),
        requestedMode = SleepCardCatalog.requestedMetricCardMode(config).toUniversalMode(),
        isEditing = isEditing,
        onModeSelected = { mode ->
            onDisplayModeChanged(config.cardId, mode.toDashboardMode())
        },
    )
}

@Composable
internal fun DeepSleepCard(
    uiState: SleepUiState,
    config: SleepMetricCardConfiguration,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
) {
    SleepMetricCard(
        title = stringResource(R.string.card_title_deep_sleep),
        valueText = buildDeepSleepText(uiState.latestMetrics),
        secondaryText = stringResource(R.string.card_target_deep_sleep),
        status = uiState.latestSummary?.deepSleepStatus() ?: MetricStatus.NO_DATA,
        tooltip = stringResource(R.string.tooltip_deep_sleep),
        rawValue = uiState.latestSummary?.deepSleepPercent,
        maxScore = 100f,
        supportedModes = supportedModes(SleepCardCatalog.metricCardSpec(config.cardId)),
        requestedMode = SleepCardCatalog.requestedMetricCardMode(config).toUniversalMode(),
        isEditing = uiState.isManagingSleepMetricCards,
        onModeSelected = { mode ->
            onDisplayModeChanged(config.cardId, mode.toDashboardMode())
        },
    )
}

@Composable
internal fun RemSleepCard(
    uiState: SleepUiState,
    config: SleepMetricCardConfiguration,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
) {
    SleepMetricCard(
        title = stringResource(R.string.card_title_rem_sleep),
        valueText = buildRemSleepText(uiState.latestMetrics),
        secondaryText = stringResource(R.string.card_target_rem_sleep),
        status = uiState.latestSummary?.remSleepStatus() ?: MetricStatus.NO_DATA,
        tooltip = stringResource(R.string.tooltip_rem_sleep),
        rawValue = uiState.latestSummary?.remSleepPercent,
        maxScore = 100f,
        supportedModes = supportedModes(SleepCardCatalog.metricCardSpec(config.cardId)),
        requestedMode = SleepCardCatalog.requestedMetricCardMode(config).toUniversalMode(),
        isEditing = uiState.isManagingSleepMetricCards,
        onModeSelected = { mode ->
            onDisplayModeChanged(config.cardId, mode.toDashboardMode())
        },
    )
}

@Composable
internal fun NapDurationCard(metrics: DailyMetrics?) {
    SleepMetricCard(
        title = stringResource(R.string.card_title_nap_duration),
        valueText = metrics?.napDurationDisplay ?: DateFormatUtils.formatSleepDuration(0),
        status = MetricStatus.NEUTRAL,
        tooltip = stringResource(R.string.tooltip_nap_duration),
    )
}

@Composable
internal fun NapCountCard(metrics: DailyMetrics?) {
    SleepMetricCard(
        title = stringResource(R.string.card_title_nap_count),
        valueText = buildNapCountText(metrics),
        status = MetricStatus.NEUTRAL,
        tooltip = stringResource(R.string.tooltip_nap_count),
    )
}

@Composable
internal fun SleepMetricCard(
    title: String,
    valueText: String,
    status: MetricStatus,
    tooltip: String,
    modifier: Modifier = Modifier,
    unitText: String = "",
    secondaryText: String? = null,
    rawValue: Float? = null,
    maxScore: Float = 100f,
    deltaText: String? = null,
    deltaOutcome: DeltaOutcome? = null,
    supportedModes: List<UniversalCardDisplayMode> = VALUE_ONLY_MODES,
    requestedMode: UniversalCardDisplayMode = UniversalCardDisplayMode.VALUE,
    isEditing: Boolean = false,
    onModeSelected: (UniversalCardDisplayMode) -> Unit = {},
    tooltipDescription: String? = null,
) {
    val secondary = deltaText ?: secondaryText
    UniversalMetricCard(
        presentation =
            UniversalMetricPresentation(
                title = title,
                valueText = valueText,
                unitText = unitText,
                secondaryText = secondary,
                deltaOutcome = deltaOutcome,
                status = status,
                tooltip = tooltipDescription ?: tooltip,
                accessibilityDescription = "$title: $valueText",
                visual = UniversalMetricScalePreparer.score(rawValue, 0f, maxScore),
            ),
        specification =
            UniversalMetricCardSpec(
                supportedModes = supportedModes,
                usesDeltaPill = deltaText != null,
            ),
        requestedMode = requestedMode,
        isEditing = isEditing,
        onModeSelected = onModeSelected,
        modifier = modifier,
    )
}
