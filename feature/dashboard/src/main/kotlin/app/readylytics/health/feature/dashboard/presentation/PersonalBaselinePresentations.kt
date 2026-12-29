package app.readylytics.health.feature.dashboard.presentation

import app.readylytics.health.core.model.domain.model.BaselineArrow
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.PersonalBaselineAssessment
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.util.ResourceProvider
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricScalePreparer
import kotlin.math.abs
import app.readylytics.health.core.ui.R as CoreUiR
import app.readylytics.health.feature.dashboard.R as DashboardR

/** Cards that compare a reading with the user's own baseline: HRV and resting heart rate. */
internal class PersonalBaselinePresentations(
    private val resourceProvider: ResourceProvider,
    private val helpers: DashboardMetricPresentationHelpers,
) {
    fun hrv(
        metrics: DailyMetrics?,
        prefs: UserPreferences,
        assessment: PersonalBaselineAssessment,
    ): UniversalMetricPresentation {
        val baseline = assessment.baseline?.toFloat()
        val poorRatio = prefs.hrvWarningThreshold - (1f - prefs.hrvWarningThreshold)
        val visual =
            UniversalMetricScalePreparer.personalBaseline(
                value = assessment.value?.toFloat(),
                baseline = baseline,
                axisMinimumRatio = poorRatio,
                axisMaximumRatio = 1f + (1f - poorRatio),
                baselineReady = baseline != null && baseline > 0f,
            )
        val status = assessment.status
        val title = resourceProvider.getString(DashboardR.string.card_title_hrv)
        val valueText = metrics?.nocturnalHrvRounded?.toString() ?: "—"
        val unitText = resourceProvider.getString(CoreUiR.string.unit_ms)

        return UniversalMetricPresentation(
            title = title,
            valueText = valueText,
            unitText = unitText,
            secondaryText = baselineDeltaText(baselineArrow(assessment.delta), assessment.delta, unitText),
            status = status,
            tooltip = hrvTooltip(metrics, assessment),
            accessibilityDescription =
                visual.unavailableReason?.let { helpers.unavailableDescription(title, it) }
                    ?: personalBaselineDescription(
                        title,
                        "$valueText $unitText",
                        visual.ratio,
                        prefs.hrvOptimalThreshold,
                        prefs.hrvWarningThreshold,
                        higherIsBetter = true,
                        status = status,
                    ),
            visual = visual,
        )
    }

    fun restingHeartRate(
        metrics: DailyMetrics?,
        prefs: UserPreferences,
        assessment: PersonalBaselineAssessment,
        isSleep: Boolean,
    ): UniversalMetricPresentation {
        val visual = rhrVisual(assessment, prefs)
        val title =
            resourceProvider.getString(
                if (isSleep) DashboardR.string.card_title_sleep_rhr else DashboardR.string.card_title_resting_hr,
            )
        val valueText = metrics?.restingHeartRateRounded?.toString() ?: "—"
        val unitText = resourceProvider.getString(CoreUiR.string.unit_bpm)
        val status = assessment.status

        return UniversalMetricPresentation(
            title = title,
            valueText = valueText,
            unitText = unitText,
            secondaryText = baselineDeltaText(baselineArrow(assessment.delta), assessment.delta, unitText),
            status = status,
            tooltip = rhrTooltip(assessment, isSleep),
            accessibilityDescription =
                visual.unavailableReason?.let { helpers.unavailableDescription(title, it) }
                    ?: personalBaselineDescription(
                        title,
                        "$valueText $unitText",
                        visual.ratio,
                        prefs.rhrOptimalThreshold,
                        prefs.rhrWarningThreshold,
                        higherIsBetter = false,
                        status = status,
                    ),
            visual = visual,
        )
    }

    private fun rhrVisual(
        assessment: PersonalBaselineAssessment,
        prefs: UserPreferences,
    ) = run {
        val baseline = assessment.baseline?.toFloat()
        val poorRatio = prefs.rhrWarningThreshold + (prefs.rhrWarningThreshold - 1f)
        UniversalMetricScalePreparer.personalBaseline(
            value = assessment.value?.toFloat(),
            baseline = baseline,
            axisMinimumRatio = 1f - (poorRatio - 1f),
            axisMaximumRatio = poorRatio,
            baselineReady = baseline != null && baseline > 0f,
        )
    }

    private fun personalBaselineDescription(
        title: String,
        valueText: String,
        ratio: Float?,
        optimalThreshold: Float,
        warningThreshold: Float,
        higherIsBetter: Boolean,
        status: MetricStatus,
    ): String {
        val lowerBound = 1f - (warningThreshold + (warningThreshold - 1f) - 1f)
        val relation =
            when {
                higherIsBetter && ratio != null && ratio >= optimalThreshold ->
                    DashboardR.string.personal_baseline_above_range_description
                higherIsBetter && ratio != null && ratio <= warningThreshold ->
                    DashboardR.string.personal_baseline_below_range_description
                !higherIsBetter && ratio != null && ratio > warningThreshold ->
                    DashboardR.string.personal_baseline_above_range_description
                !higherIsBetter && ratio != null && ratio < lowerBound ->
                    DashboardR.string.personal_baseline_below_range_description
                else -> DashboardR.string.personal_baseline_within_range_description
            }
        return resourceProvider.getString(
            DashboardR.string.semantics_value_note_status_format,
            title,
            valueText,
            resourceProvider.getString(relation),
            helpers.classificationText(status),
        )
    }

    private fun hrvTooltip(
        metrics: DailyMetrics?,
        assessment: PersonalBaselineAssessment,
    ): String =
        buildString {
            append(resourceProvider.getString(CoreUiR.string.tooltip_sleep_hrv))
            val baseline = assessment.baseline
            val arrow = baselineArrow(assessment.delta)?.symbol
            val difference = assessment.delta?.let(::abs)
            when {
                baseline == null ->
                    append(resourceProvider.getString(CoreUiR.string.tooltip_sleep_hrv_no_baseline))
                arrow != null && difference != null ->
                    append(
                        resourceProvider.getString(
                            CoreUiR.string.tooltip_sleep_hrv_baseline,
                            baseline,
                            arrow,
                            difference,
                        ),
                    )
                else ->
                    append(resourceProvider.getString(CoreUiR.string.tooltip_sleep_hrv_baseline_no_today, baseline))
            }
            val zScore = metrics?.zLnHrvDisplay
            val sigma = metrics?.hrvSigmaDisplay
            if (zScore != null && sigma != null) {
                append(resourceProvider.getString(CoreUiR.string.tooltip_sleep_hrv_diagnostics, zScore, sigma))
            }
        }

    private fun rhrTooltip(
        assessment: PersonalBaselineAssessment,
        isSleep: Boolean,
    ): String {
        val baseline = assessment.baseline
        val arrow = baselineArrow(assessment.delta)?.symbol
        val difference = assessment.delta?.let(::abs)
        val tooltipResources =
            if (isSleep) {
                CoreUiR.string.tooltip_sleep_rhr_baseline to CoreUiR.string.tooltip_sleep_rhr_no_baseline
            } else {
                DashboardR.string.tooltip_resting_hr_baseline to DashboardR.string.tooltip_resting_hr_no_baseline
            }
        val details =
            if (baseline != null && arrow != null && difference != null) {
                resourceProvider.getString(tooltipResources.first, baseline, arrow, difference)
            } else {
                resourceProvider.getString(tooltipResources.second)
            }
        return if (isSleep) resourceProvider.getString(CoreUiR.string.tooltip_sleep_rhr) + details else details
    }

    private fun baselineArrow(delta: Int?): BaselineArrow? =
        when {
            delta == null -> null
            delta > 0 -> BaselineArrow.UP
            delta < 0 -> BaselineArrow.DOWN
            else -> BaselineArrow.EQUAL
        }

    private fun baselineDeltaText(
        arrow: BaselineArrow?,
        difference: Int?,
        unitText: String,
    ): String? {
        if (arrow == null || difference == null) return null

        return when (arrow) {
            BaselineArrow.EQUAL -> resourceProvider.getString(CoreUiR.string.delta_no_change)
            BaselineArrow.UP ->
                resourceProvider.getString(
                    CoreUiR.string.delta_up_format,
                    resourceProvider.getString(CoreUiR.string.delta_up),
                    "$difference $unitText",
                )
            BaselineArrow.DOWN ->
                resourceProvider.getString(
                    CoreUiR.string.delta_up_format,
                    resourceProvider.getString(CoreUiR.string.delta_down),
                    "${abs(difference)} $unitText",
                )
        }
    }
}
