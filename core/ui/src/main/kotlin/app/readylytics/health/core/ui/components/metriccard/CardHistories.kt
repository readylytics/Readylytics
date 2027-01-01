package app.readylytics.health.core.ui.components.metriccard

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailySeries

/**
 * How one metric is charted: the smallest value range a chart height stands for, in the metric's
 * stored unit, where its bars start and what a full bar stands for.
 */
private data class ChartSpec(
    val minimumSpan: Float,
    val scale: HistoryScale,
    val fullScale: Float = 0f,
)

private fun totals(minimumSpan: Float) = ChartSpec(minimumSpan, HistoryScale.FROM_ZERO)

private fun measurement(minimumSpan: Float) = ChartSpec(minimumSpan, HistoryScale.DATA_RANGE)

// Fixed bar tops, whatever the other days reached: a score of 75 out of 100 fills three quarters.
private val SCORE = ChartSpec(minimumSpan = 20f, scale = HistoryScale.FROM_ZERO, fullScale = 100f)
private val RAS = SCORE.copy(fullScale = 125f)
private val HEART_RATE = measurement(6f)

private val CHART_SPECS: Map<CardId, ChartSpec> =
    mapOf(
        CardId.SLEEP_SCORE to SCORE,
        CardId.READINESS to SCORE,
        CardId.TRAINING_READINESS to SCORE,
        CardId.RAS_DAILY to RAS,
        CardId.STEPS to totals(2000f),
        CardId.SLEEP_DURATION to totals(120f),
        CardId.STRAIN_RATIO to totals(0.4f),
        CardId.RESIDUAL_FATIGUE to totals(20f),
        CardId.TSB to totals(10f),
        CardId.HRV to measurement(10f),
        CardId.RESTING_HR to HEART_RATE,
        CardId.SLEEP_RHR to HEART_RATE,
        CardId.WEIGHT to measurement(2f),
        CardId.BODY_FAT to measurement(2f),
        CardId.OXYGEN_SATURATION to measurement(4f),
        CardId.BODY_TEMPERATURE to measurement(1f),
        CardId.CARDIO_FITNESS to measurement(4f),
    )

/** Adds how each card draws its series. Every card with a series needs an entry in [CHART_SPECS]. */
fun Map<CardId, DailySeries>.toCardHistories(): Map<CardId, UniversalMetricHistory> =
    mapValues { (cardId, series) ->
        val spec = CHART_SPECS.getValue(cardId)
        UniversalMetricHistory(
            values = series.values,
            reference = series.reference,
            minimumSpan = spec.minimumSpan,
            scale = spec.scale,
            endDate = series.endDate,
            fullScale = spec.fullScale,
        )
    }
