package app.readylytics.health.feature.dashboard.presentation

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailyMetricsMapper
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.LoadSourceSelector
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.PersonalBaselineAssessment
import app.readylytics.health.core.model.domain.model.SleepSessionSummary
import app.readylytics.health.core.model.domain.model.rasStatus
import app.readylytics.health.core.model.domain.model.sleepDurationStatus
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.util.ResourceProvider
import app.readylytics.health.core.ui.common.DateFormatUtils
import app.readylytics.health.core.ui.common.DeltaDirection
import app.readylytics.health.core.ui.common.assessDeltaOutcome
import app.readylytics.health.core.ui.components.GOAL_FILL_CAP_FRACTION
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricScalePreparer
import javax.inject.Inject
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR
import app.readylytics.health.feature.dashboard.R as DashboardR

class DashboardRecoveryMetricPresentationFactory
    @Inject
    constructor(
        private val resourceProvider: ResourceProvider,
    ) {
        private val helpers = DashboardMetricPresentationHelpers(resourceProvider)
        private val baselinePresentations = PersonalBaselinePresentations(resourceProvider, helpers)

        fun build(
            summary: DailySummary?,
            metrics: DailyMetrics?,
            preferences: UserPreferences,
            lastSleepSession: SleepSessionSummary?,
            hrvAssessment: PersonalBaselineAssessment,
            rhrAssessment: PersonalBaselineAssessment,
            sleepingHrAssessment: PersonalBaselineAssessment,
            todayRasIncrease: Float? = null,
        ): Map<CardId, UniversalMetricPresentation> =
            mapOf(
                CardId.SLEEP_DURATION to sleepDurationPresentation(summary, metrics, preferences, lastSleepSession),
                CardId.HRV to baselinePresentations.hrv(metrics, preferences, hrvAssessment),
                CardId.SLEEP_RHR to
                    baselinePresentations.heartRate(preferences, sleepingHrAssessment, isSleep = true),
                CardId.RESTING_HR to
                    baselinePresentations.heartRate(preferences, rhrAssessment, isSleep = false),
                CardId.RAS_DAILY to rasPresentation(summary, metrics, preferences, todayRasIncrease),
            )

        private fun sleepDurationPresentation(
            summary: DailySummary?,
            metrics: DailyMetrics?,
            preferences: UserPreferences,
            lastSleepSession: SleepSessionSummary?,
        ): UniversalMetricPresentation {
            val goalMinutes = (preferences.goalSleepHours * 60).toInt()
            val durationVisual =
                UniversalMetricScalePreparer.goal(
                    value = summary?.sleepDurationMinutes?.toFloat(),
                    target = goalMinutes.toFloat(),
                )
            val title = resourceProvider.getString(DashboardR.string.card_title_sleep_duration)
            val valueText = metrics?.sleepDurationDisplay ?: "—"
            val goalText = DailyMetricsMapper.formatSleepDuration(goalMinutes) ?: "—"
            val status = summary?.sleepDurationStatus(goalMinutes) ?: MetricStatus.CALIBRATING
            val reason = durationVisual.unavailableReason
            val description =
                when {
                    reason != null ->
                        helpers.unavailableDescription(title, reason)
                    durationVisual.isAboveTarget ->
                        resourceProvider.getString(
                            DashboardR.string.semantics_goal_above_target_status_format,
                            title,
                            valueText,
                            helpers.classificationText(status),
                        )
                    else ->
                        resourceProvider.getString(
                            DashboardR.string.semantics_goal_status_format,
                            title,
                            valueText,
                            goalText,
                            helpers.classificationText(status),
                        )
                }
            val tooltip = resourceProvider.getString(CoreUiR.string.tooltip_sleep_duration, goalText)
            val zone = preferences.scoringZone()
            val durationSplit = DailyMetricsMapper.formatSleepDurationSplit(summary?.sleepDurationMinutes)

            return UniversalMetricPresentation(
                title = title,
                valueText = valueText,
                unitText = "",
                gaugeValueTextOverride = durationSplit?.first,
                gaugeUnitTextOverride = durationSplit?.second,
                secondaryText =
                    lastSleepSession?.let { session ->
                        resourceProvider.getString(
                            DashboardR.string.sleep_session_time_range_format,
                            DateFormatUtils.epochMilliToTimeString(session.startTime, zone),
                            DateFormatUtils.epochMilliToTimeString(session.endTime, zone),
                        )
                    },
                status = status,
                tooltip = tooltip,
                accessibilityDescription = description,
                visual = durationVisual,
            )
        }

        private fun rasPresentation(
            summary: DailySummary?,
            metrics: DailyMetrics?,
            preferences: UserPreferences,
            todayRasIncrease: Float? = null,
        ): UniversalMetricPresentation {
            val value = summary?.let { LoadSourceSelector.selectTotalRas(it, preferences.rasSourceMode) }
            val visual =
                UniversalMetricScalePreparer.score(
                    value,
                    0f,
                    100f / GOAL_FILL_CAP_FRACTION,
                )
            val title = resourceProvider.getString(DashboardR.string.card_title_ras_daily)
            val valueText = metrics?.rasRounded?.toString() ?: "—"
            val status = value.rasStatus()
            val rasIncreaseText =
                todayRasIncrease?.let { increase ->
                    if (increase > 0.005f) {
                        resourceProvider.getString(
                            CoreUiR.string.delta_up_format,
                            resourceProvider.getString(CoreUiR.string.delta_up),
                            increase.roundToInt().toString(),
                        )
                    } else {
                        resourceProvider.getString(CoreUiR.string.delta_no_change)
                    }
                }

            return UniversalMetricPresentation(
                title = title,
                valueText = valueText,
                unitText = "",
                secondaryText = rasIncreaseText,
                deltaOutcome =
                    assessDeltaOutcome(todayRasIncrease?.roundToInt(), DeltaDirection.HIGHER_IS_BETTER),
                status = status,
                tooltip = resourceProvider.getString(CoreUiR.string.tooltip_ras),
                accessibilityDescription =
                    visual.unavailableReason?.let { helpers.unavailableDescription(title, it) }
                        ?: resourceProvider.getString(
                            DashboardR.string.semantics_score_format,
                            title,
                            valueText,
                            "100",
                            helpers.classificationText(status),
                        ),
                visual = visual,
            )
        }
    }
