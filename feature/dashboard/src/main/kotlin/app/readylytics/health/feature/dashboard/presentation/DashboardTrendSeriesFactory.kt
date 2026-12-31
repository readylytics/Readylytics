package app.readylytics.health.feature.dashboard.presentation

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailyMetricsMapper
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.LoadSourceSelector
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricTrend
import app.readylytics.health.feature.dashboard.usecase.LiveResidualFatigue
import java.time.LocalDate
import javax.inject.Inject

private const val TREND_DAYS = 7
private const val MINUTES_PER_HOUR = 60

// Smallest value range a chart height stands for, per metric and in its stored unit.
private const val SCORE_SPAN = 20f
private const val HRV_SPAN_MS = 10f
private const val HEART_RATE_SPAN_BPM = 6f
private const val SLEEP_SPAN_MINUTES = 120f
private const val STRAIN_SPAN = 0.4f
private const val FATIGUE_SPAN = 20f
private const val WEIGHT_SPAN_KG = 2f
private const val BODY_FAT_SPAN_PERCENT = 2f
private const val SPO2_SPAN_PERCENT = 4f
private const val BODY_TEMPERATURE_SPAN_CELSIUS = 1f
private const val VO2_MAX_SPAN = 4f
private const val TSB_SPAN = 10f
private const val STEP_SPAN = 2000f

/**
 * Builds the per-day series behind the dashboard cards' Trend mode from stored summaries. Values are
 * read, never recalculated; reference lines are the ones the selected day's cards compare against.
 */
class DashboardTrendSeriesFactory
    @Inject
    constructor(
        private val tsbCalculator: TrainingStressBalanceCalculator,
    ) {
        /**
         * @param date selected date, the last day of every series.
         * @param summaries may cover more than the window; days outside it are ignored.
         */
        fun build(
            date: LocalDate,
            summaries: List<DailySummary>,
            preferences: UserPreferences,
            bodyTempBaseline: Float?,
            liveResidualFatigue: LiveResidualFatigue,
        ): Map<CardId, UniversalMetricTrend> {
            val byDate = summaries.associateBy { it.date }
            val days = (TREND_DAYS - 1 downTo 0).map { byDate[date.minusDays(it.toLong())] }
            val metrics = days.last()?.let { DailyMetricsMapper.toMetrics(it, preferences) }

            fun trend(
                span: Float,
                reference: Float? = null,
                value: (DailySummary) -> Float?,
            ) = UniversalMetricTrend(days.map { it?.let(value) }, reference, span)

            return recoveryTrends(preferences, metrics, ::trend) +
                loadTrends(preferences, liveResidualFatigue, ::trend) +
                bodyTrends(preferences, bodyTempBaseline, ::trend)
        }

        private fun recoveryTrends(
            preferences: UserPreferences,
            metrics: DailyMetrics?,
            trend: TrendBuilder,
        ): Map<CardId, UniversalMetricTrend> =
            mapOf(
                CardId.SLEEP_SCORE to trend(SCORE_SPAN, null) { it.sleepScore },
                CardId.HRV to
                    trend(HRV_SPAN_MS, metrics?.hrvBaselineRounded?.toFloat()) { it.nocturnalHrv?.toFloat() },
                CardId.RESTING_HR to
                    trend(HEART_RATE_SPAN_BPM, metrics?.rhrBaselineRounded?.toFloat()) {
                        it.restingHeartRate?.toFloat()
                    },
                CardId.SLEEP_RHR to
                    trend(HEART_RATE_SPAN_BPM, metrics?.sleepingHrBaselineRounded?.toFloat()) {
                        it.sleepingHeartRate?.toFloat()
                    },
                CardId.SLEEP_DURATION to
                    trend(SLEEP_SPAN_MINUTES, preferences.goalSleepHours * MINUTES_PER_HOUR) {
                        it.sleepDurationMinutes?.toFloat()
                    },
            )

        private fun loadTrends(
            preferences: UserPreferences,
            liveResidualFatigue: LiveResidualFatigue,
            trend: TrendBuilder,
        ): Map<CardId, UniversalMetricTrend> {
            val loadSource = preferences.strainLoadSourceMode
            return mapOf(
                CardId.READINESS to
                    trend(SCORE_SPAN, null) { LoadSourceSelector.selectReadiness(it, loadSource) },
                CardId.TRAINING_READINESS to
                    trend(SCORE_SPAN, null) { LoadSourceSelector.selectTrainingReadiness(it, loadSource) },
                CardId.STRAIN_RATIO to
                    trend(STRAIN_SPAN, null) { LoadSourceSelector.selectStrainRatio(it, loadSource) },
                CardId.RAS_DAILY to
                    trend(SCORE_SPAN, null) { LoadSourceSelector.selectTotalRas(it, preferences.rasSourceMode) },
                CardId.RESIDUAL_FATIGUE to
                    trend(FATIGUE_SPAN, null) { it.residualFatigue }.withLiveValue(liveResidualFatigue),
                // Workout-only on purpose: matches the TSB card.
                CardId.TSB to
                    trend(TSB_SPAN, null) {
                        tsbCalculator.calculate(it.ctlWorkoutOnly, it.atlWorkoutOnly)?.value
                    },
            )
        }

        private fun bodyTrends(
            preferences: UserPreferences,
            bodyTempBaseline: Float?,
            trend: TrendBuilder,
        ): Map<CardId, UniversalMetricTrend> =
            mapOf(
                CardId.STEPS to trend(STEP_SPAN, preferences.stepGoal.toFloat()) { it.stepCount?.toFloat() },
                CardId.WEIGHT to trend(WEIGHT_SPAN_KG, null) { it.weightKg },
                CardId.BODY_FAT to trend(BODY_FAT_SPAN_PERCENT, null) { it.bodyFatPercent },
                CardId.OXYGEN_SATURATION to trend(SPO2_SPAN_PERCENT, null) { it.avgSleepingSpo2 },
                CardId.BODY_TEMPERATURE to
                    trend(BODY_TEMPERATURE_SPAN_CELSIUS, bodyTempBaseline) { it.avgSleepingBodyTemp },
                CardId.CARDIO_FITNESS to trend(VO2_MAX_SPAN, null) { it.vo2Max },
            )

        // The card shows the fatigue decayed to now, so the series has to end on the same number.
        private fun UniversalMetricTrend.withLiveValue(live: LiveResidualFatigue): UniversalMetricTrend =
            when (live) {
                is LiveResidualFatigue.Value -> copy(values = values.dropLast(1) + live.fatigue)
                LiveResidualFatigue.Unavailable -> copy(values = values.dropLast(1) + null)
                LiveResidualFatigue.NotApplicable -> this
            }
    }

private typealias TrendBuilder = (Float, Float?, (DailySummary) -> Float?) -> UniversalMetricTrend
