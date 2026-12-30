package app.readylytics.health.feature.sleep

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.model.BaselineArrow
import app.readylytics.health.core.model.domain.model.PersonalBaselineAssessment
import app.readylytics.health.core.model.domain.model.assessRhr
import app.readylytics.health.core.model.domain.sleep.SleepCardCatalog
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.ui.components.metriccard.UniversalCardDisplayMode
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricCard
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricCardSpec
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricScalePreparer
import app.readylytics.health.core.ui.components.metriccard.baselineDeltaText
import app.readylytics.health.core.ui.components.metriccard.toUniversalMode
import kotlin.math.abs
import app.readylytics.health.core.ui.R as CoreUiR

/** The night's sleeping HR against its own 30-day baseline, rated with the RHR thresholds. */
internal fun SleepUiState.assessSleepingHr(): PersonalBaselineAssessment =
    assessRhr(
        value = latestMetrics?.sleepingHeartRateRounded,
        baseline = latestMetrics?.sleepingHrBaselineRounded,
        optimalRatio = rhrOptimalThreshold,
        warningRatio = rhrWarningThreshold,
    )

@Composable
internal fun SleepHrCard(
    uiState: SleepUiState,
    configuration: SleepMetricCardConfiguration,
    onModeSelected: (UniversalCardDisplayMode) -> Unit,
) {
    val assessment = uiState.assessSleepingHr()
    val title = stringResource(R.string.card_title_sleep_hr)
    val unit = stringResource(CoreUiR.string.unit_bpm)
    val valueText = assessment.value?.toString() ?: stringResource(CoreUiR.string.metric_value_unavailable)
    val deltaText = baselineDeltaText(assessment.delta, unit)

    UniversalMetricCard(
        presentation =
            UniversalMetricPresentation(
                title = title,
                valueText = valueText,
                unitText = unit,
                secondaryText = deltaText,
                status = assessment.status,
                tooltip = sleepHrTooltip(assessment),
                accessibilityDescription = "$title: $valueText $unit",
                visual = UniversalMetricScalePreparer.heartRateBaseline(assessment, uiState.rhrWarningThreshold),
            ),
        specification =
            UniversalMetricCardSpec(
                supportedModes =
                    SleepCardCatalog
                        .metricCardSpec(configuration.cardId)
                        ?.supportedModes
                        .orEmpty()
                        .map { it.toUniversalMode() },
                usesDeltaPill = deltaText != null,
            ),
        requestedMode = SleepCardCatalog.requestedMetricCardMode(configuration).toUniversalMode(),
        isEditing = uiState.isManagingSleepMetricCards,
        onModeSelected = onModeSelected,
    )
}

@Composable
private fun sleepHrTooltip(assessment: PersonalBaselineAssessment): String {
    val baseline = assessment.baseline
    val delta = assessment.delta
    val details =
        if (baseline != null && delta != null) {
            val arrow =
                when {
                    delta > 0 -> BaselineArrow.UP
                    delta < 0 -> BaselineArrow.DOWN
                    else -> BaselineArrow.EQUAL
                }
            stringResource(CoreUiR.string.tooltip_sleep_rhr_baseline, baseline, arrow.symbol, abs(delta))
        } else {
            stringResource(CoreUiR.string.tooltip_sleep_rhr_no_baseline)
        }
    return stringResource(CoreUiR.string.tooltip_sleep_rhr) + details
}
