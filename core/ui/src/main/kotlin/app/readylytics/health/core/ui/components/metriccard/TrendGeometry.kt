package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * Pixel positions of the Trend line of a [UniversalMetricHistory].
 *
 * @property runs consecutive days with data; a missing day ends a run, so it shows as a gap.
 */
internal data class TrendGeometry(
    val runs: List<List<Offset>>,
    val referenceY: Float?,
    val selectedDay: Offset?,
)

internal fun trendGeometry(
    history: UniversalMetricHistory,
    size: Size,
    inset: Float,
): TrendGeometry {
    val bounds = listOfNotNull(history.reference) + history.values.filterNotNull()
    if (bounds.isEmpty()) return TrendGeometry(emptyList(), null, null)
    val low = bounds.min()
    val high = bounds.max()
    val span = maxOf(high - low, history.minimumSpan)
    val bottom = (low + high - span) / 2f
    val height = size.height - 2 * inset
    val stepX = (size.width - 2 * inset) / (history.values.size - 1).coerceAtLeast(1)

    fun y(value: Float): Float = if (span > 0f) inset + height * (1f - (value - bottom) / span) else size.height / 2f

    val points = history.values.mapIndexed { index, value -> value?.let { Offset(inset + index * stepX, y(it)) } }
    val runs = mutableListOf<List<Offset>>()
    var run = mutableListOf<Offset>()
    for (point in points + null) {
        if (point != null) {
            run.add(point)
        } else if (run.isNotEmpty()) {
            runs.add(run)
            run = mutableListOf()
        }
    }
    return TrendGeometry(runs, history.reference?.let(::y), points.lastOrNull())
}
