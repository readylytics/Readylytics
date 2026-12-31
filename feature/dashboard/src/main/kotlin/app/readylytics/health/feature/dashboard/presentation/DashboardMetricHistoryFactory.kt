package app.readylytics.health.feature.dashboard.presentation

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailyMetricsMapper
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.LoadSourceSelector
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator
import app.readylytics.health.core.ui.components.metriccard.HistoryScale
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricHistory
import app.readylytics.health.feature.dashboard.usecase.LiveResidualFatigue
import java.time.LocalDate
import javax.inject.Inject

private const val HISTORY_DAYS = 7
private const val MINUTES_PER_HOUR = 60

/**
 * How one metric is charted: the smallest value range a chart height stands for, in the metric's
 * stored unit, and where its bars start.
 */
private data class ChartSpec(
    val minimumSpan: Float,
    val scale: HistoryScale,
)

private fun totals(minimumSpan: Float) = ChartSpec(minimumSpan, HistoryScale.FROM_ZERO)

private fun measurement(minimumSpan: Float) = ChartSpec(minimumSpan, HistoryScale.DATA_RANGE)

private val SCORE = totals(20f)
private val STEPS = totals(2000f)
private val SLEEP_DURATION = totals(120f)
private val STRAIN = totals(0.4f)
private val FATIGUE = totals(20f)
private val TSB = totals(10f)
private val HRV = measurement(10f)
private val HEART_RATE = measurement(6f)
private val WEIGHT = measurement(2f)
private val BODY_FAT = measurement(2f)
private val SPO2 = measurement(4f)
private val BODY_TEMPERATURE = measurement(1f)
private val VO2_MAX = measurement(4f)

/** The stored days ending on the selected date, oldest first; null for a day without a summary. */
private class HistoryWindow(
    date: LocalDate,
    summaries: List<DailySummary>,
) {
    private val endDate = date
    private val days =
        summaries.associateBy { it.date }.let { byDate ->
            (HISTORY_DAYS - 1 downTo 0).map { byDate[date.minusDays(it.toLong())] }
        }

    /** @param reference asked for every stored day, since a personal baseline moves from day to day. */
    fun history(
        spec: ChartSpec,
        reference: (DailySummary) -> Float? = { null },
        value: (DailySummary) -> Float?,
    ) = UniversalMetricHistory(
        values = days.map { it?.let(value) },
        reference = days.map { it?.let(reference) },
        minimumSpan = spec.minimumSpan,
        scale = spec.scale,
        endDate = endDate,
    )
}

/**
 * Builds the per-day series behind the dashboard cards' Trend and Daily bars modes from stored
 * summaries. Values are read, never recalculated. Personal baselines are the ones stored for each day,
 * as on the Vitals tab; goals, and the body temperature baseline as there, are the same for all days.
 */
class DashboardMetricHistoryFactory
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
        ): Map<CardId, UniversalMetricHistory> {
            val window = HistoryWindow(date, summaries)

            return window.recoveryHistories(preferences) +
                window.loadHistories(preferences, liveResidualFatigue) +
                window.bodyHistories(preferences, bodyTempBaseline)
        }

        private fun HistoryWindow.recoveryHistories(
            preferences: UserPreferences,
        ): Map<CardId, UniversalMetricHistory> {
            val sleepGoalMinutes = preferences.goalSleepHours * MINUTES_PER_HOUR
            return mapOf(
                CardId.SLEEP_SCORE to history(SCORE) { it.sleepScore },
                CardId.HRV to
                    history(HRV, { DailyMetricsMapper.hrvBaselineRounded(it, preferences)?.toFloat() }) {
                        it.nocturnalHrv?.toFloat()
                    },
                CardId.RESTING_HR to
                    history(HEART_RATE, { DailyMetricsMapper.rhrBaselineRounded(it, preferences)?.toFloat() }) {
                        it.restingHeartRate?.toFloat()
                    },
                CardId.SLEEP_RHR to
                    history(
                        HEART_RATE,
                        { DailyMetricsMapper.toMetrics(it, preferences).sleepingHrBaselineRounded?.toFloat() },
                    ) { it.sleepingHeartRate?.toFloat() },
                CardId.SLEEP_DURATION to
                    history(SLEEP_DURATION, { sleepGoalMinutes }) { it.sleepDurationMinutes?.toFloat() },
            )
        }

        private fun HistoryWindow.loadHistories(
            preferences: UserPreferences,
            liveResidualFatigue: LiveResidualFatigue,
        ): Map<CardId, UniversalMetricHistory> {
            val loadSource = preferences.strainLoadSourceMode
            return mapOf(
                CardId.READINESS to history(SCORE) { LoadSourceSelector.selectReadiness(it, loadSource) },
                CardId.TRAINING_READINESS to
                    history(SCORE) { LoadSourceSelector.selectTrainingReadiness(it, loadSource) },
                CardId.STRAIN_RATIO to history(STRAIN) { LoadSourceSelector.selectStrainRatio(it, loadSource) },
                CardId.RAS_DAILY to
                    history(SCORE) { LoadSourceSelector.selectTotalRas(it, preferences.rasSourceMode) },
                CardId.RESIDUAL_FATIGUE to
                    history(FATIGUE) { it.residualFatigue }.withLiveValue(liveResidualFatigue),
                // Workout-only on purpose: matches the TSB card.
                CardId.TSB to
                    history(TSB) { tsbCalculator.calculate(it.ctlWorkoutOnly, it.atlWorkoutOnly)?.value },
            )
        }

        private fun HistoryWindow.bodyHistories(
            preferences: UserPreferences,
            bodyTempBaseline: Float?,
        ): Map<CardId, UniversalMetricHistory> =
            mapOf(
                CardId.STEPS to history(STEPS, { preferences.stepGoal.toFloat() }) { it.stepCount?.toFloat() },
                CardId.WEIGHT to history(WEIGHT) { it.weightKg },
                CardId.BODY_FAT to history(BODY_FAT) { it.bodyFatPercent },
                CardId.OXYGEN_SATURATION to history(SPO2) { it.avgSleepingSpo2 },
                CardId.BODY_TEMPERATURE to
                    history(BODY_TEMPERATURE, { bodyTempBaseline }) { it.avgSleepingBodyTemp },
                CardId.CARDIO_FITNESS to history(VO2_MAX) { it.vo2Max },
            )

        // The card shows the fatigue decayed to now, so the series has to end on the same number.
        private fun UniversalMetricHistory.withLiveValue(live: LiveResidualFatigue): UniversalMetricHistory =
            when (live) {
                is LiveResidualFatigue.Value -> copy(values = values.dropLast(1) + live.fatigue)
                LiveResidualFatigue.Unavailable -> copy(values = values.dropLast(1) + null)
                LiveResidualFatigue.NotApplicable -> this
            }
    }
