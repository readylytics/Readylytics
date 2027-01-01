package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.runtime.Immutable
import java.time.LocalDate

/** Where the chart of a [UniversalMetricHistory] starts. */
enum class HistoryScale {
    /** Totals and scores: bar heights are proportional to the value. */
    FROM_ZERO,

    /** Measurements far from zero, such as weight: from zero every day would look the same. */
    DATA_RANGE,
}

/**
 * Per-day values behind a card's Trend and Daily bars modes.
 *
 * @property values one entry per day, oldest first; the last one is the selected date. Null marks a
 * day without data. Units are only meaningful relative to [reference] and [minimumSpan].
 * @property reference personal baseline or goal per day, aligned with [values] and drawn as a dashed
 * line. A personal baseline moves from day to day, a goal repeats. Empty when there is none.
 * @property minimumSpan smallest value range the chart height represents, so that day-to-day noise
 * of a stable metric does not look like a large swing.
 * @property scale lower end of the Daily bars; the Trend line always follows the data range.
 * @property fullScale value a full Daily bar stands for, such as 100 for a score; higher values are
 * cut off there. Zero scales the bars to the highest value of the days.
 * @property endDate day of the last value, used for the weekday labels.
 */
@Immutable
data class UniversalMetricHistory(
    val values: List<Float?>,
    val reference: List<Float?> = emptyList(),
    val minimumSpan: Float = 0f,
    val scale: HistoryScale = HistoryScale.FROM_ZERO,
    val endDate: LocalDate? = null,
    val fullScale: Float = 0f,
) {
    /** A line needs at least two days with data. */
    val canDrawLine: Boolean get() = values.count { it != null } >= 2

    /** A single day already makes a bar. */
    val canDrawBars: Boolean get() = values.any { it != null }
}
