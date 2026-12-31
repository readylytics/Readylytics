package app.readylytics.health.core.scoring.domain.dashboard

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailyMetricsMapper
import app.readylytics.health.core.model.domain.model.DailySeries
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.LoadSourceSelector
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator
import java.time.LocalDate
import javax.inject.Inject

/** Days behind a card's chart, the selected date included. */
const val METRIC_HISTORY_DAYS = 7

private const val MINUTES_PER_HOUR = 60

/** The stored days ending on [endDate], oldest first; null for a day without a summary. */
private class HistoryWindow(
    private val endDate: LocalDate,
    summaries: List<DailySummary>,
) {
    private val days =
        summaries.associateBy { it.date }.let { byDate ->
            (METRIC_HISTORY_DAYS - 1 downTo 0).map { byDate[endDate.minusDays(it.toLong())] }
        }

    /** @param reference asked for every stored day, since a personal baseline moves from day to day. */
    fun series(
        reference: (DailySummary) -> Float? = { null },
        value: (DailySummary) -> Float?,
    ) = DailySeries(
        endDate = endDate,
        values = days.map { it?.let(value) },
        reference = days.map { it?.let(reference) },
    )
}

/**
 * Builds the per-day series behind the metric cards' Trend and Daily bars modes from stored summaries,
 * for every card that keeps a value per day. Values are read, never recalculated. Personal baselines are
 * the ones stored for each day, as on the Vitals charts; goals, and the body temperature baseline as
 * there, are the same for all days.
 */
class BuildMetricHistoriesUseCase
    @Inject
    constructor(
        private val tsbCalculator: TrainingStressBalanceCalculator,
    ) {
        /**
         * @param date selected date, the last day of every series.
         * @param summaries may cover more than the window; days outside it are ignored.
         */
        operator fun invoke(
            date: LocalDate,
            summaries: List<DailySummary>,
            preferences: UserPreferences,
            bodyTempBaseline: Float? = null,
        ): Map<CardId, DailySeries> {
            val window = HistoryWindow(date, summaries)

            return window.recoverySeries(preferences) +
                window.loadSeries(preferences) +
                window.bodySeries(preferences, bodyTempBaseline)
        }

        private fun HistoryWindow.recoverySeries(preferences: UserPreferences): Map<CardId, DailySeries> {
            val sleepGoalMinutes = preferences.goalSleepHours * MINUTES_PER_HOUR
            return mapOf(
                CardId.SLEEP_SCORE to series { it.sleepScore },
                CardId.HRV to
                    series({ DailyMetricsMapper.hrvBaselineRounded(it, preferences)?.toFloat() }) {
                        it.nocturnalHrv?.toFloat()
                    },
                CardId.RESTING_HR to
                    series({ DailyMetricsMapper.rhrBaselineRounded(it, preferences)?.toFloat() }) {
                        it.restingHeartRate?.toFloat()
                    },
                CardId.SLEEP_RHR to
                    series(
                        { DailyMetricsMapper.toMetrics(it, preferences).sleepingHrBaselineRounded?.toFloat() },
                    ) { it.sleepingHeartRate?.toFloat() },
                CardId.SLEEP_DURATION to series({ sleepGoalMinutes }) { it.sleepDurationMinutes?.toFloat() },
            )
        }

        private fun HistoryWindow.loadSeries(preferences: UserPreferences): Map<CardId, DailySeries> {
            val loadSource = preferences.strainLoadSourceMode
            return mapOf(
                CardId.READINESS to series { LoadSourceSelector.selectReadiness(it, loadSource) },
                CardId.TRAINING_READINESS to
                    series { LoadSourceSelector.selectTrainingReadiness(it, loadSource) },
                CardId.STRAIN_RATIO to series { LoadSourceSelector.selectStrainRatio(it, loadSource) },
                CardId.RAS_DAILY to series { LoadSourceSelector.selectTotalRas(it, preferences.rasSourceMode) },
                CardId.RESIDUAL_FATIGUE to series { it.residualFatigue },
                // Workout-only on purpose: matches the TSB card.
                CardId.TSB to series { tsbCalculator.calculate(it.ctlWorkoutOnly, it.atlWorkoutOnly)?.value },
            )
        }

        private fun HistoryWindow.bodySeries(
            preferences: UserPreferences,
            bodyTempBaseline: Float?,
        ): Map<CardId, DailySeries> =
            mapOf(
                CardId.STEPS to series({ preferences.stepGoal.toFloat() }) { it.stepCount?.toFloat() },
                CardId.WEIGHT to series { it.weightKg },
                CardId.BODY_FAT to series { it.bodyFatPercent },
                CardId.OXYGEN_SATURATION to series { it.avgSleepingSpo2 },
                CardId.BODY_TEMPERATURE to series({ bodyTempBaseline }) { it.avgSleepingBodyTemp },
                CardId.CARDIO_FITNESS to series { it.vo2Max },
            )
    }
