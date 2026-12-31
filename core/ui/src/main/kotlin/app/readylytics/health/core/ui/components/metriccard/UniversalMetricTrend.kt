package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.runtime.Immutable

/**
 * Per-day history behind a card's Trend mode.
 *
 * @property values one entry per day, oldest first; the last one is the selected date. Null marks a
 * day without data. Units are only meaningful relative to [reference] and [minimumSpan].
 * @property reference personal baseline or goal, drawn as a dashed line; null when there is none.
 * @property minimumSpan smallest value range the chart height represents, so that day-to-day noise
 * of a stable metric does not look like a large swing.
 */
@Immutable
data class UniversalMetricTrend(
    val values: List<Float?>,
    val reference: Float? = null,
    val minimumSpan: Float = 0f,
) {
    /** A line needs at least two days with data. */
    val isDrawable: Boolean get() = values.count { it != null } >= 2
}
