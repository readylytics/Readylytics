package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

// Share of each day's slot taken by its pill track.
private const val TRACK_WIDTH_FRACTION = 0.72f

// Room below the lowest day on a data-range scale, so that its bar is still visible.
private const val DATA_RANGE_FLOOR_FRACTION = 0.25f

/**
 * Pixel positions of the Daily bars of a [UniversalMetricHistory].
 *
 * @property tracks one full-height slot per day.
 * @property fills the filled part of each day's track; null for a day without data.
 * @property reference points of the dashed reference line, see [referencePoints]; empty without one.
 */
internal data class DailyBarGeometry(
    val tracks: List<Rect>,
    val fills: List<Rect?>,
    val reference: List<Offset>,
)

/**
 * @param maxBarWidth keeps pills slim on wide cards.
 * @param minFillHeight makes a zero distinguishable from a day without data.
 */
internal fun dailyBarGeometry(
    history: UniversalMetricHistory,
    size: Size,
    maxBarWidth: Float,
    minFillHeight: Float,
): DailyBarGeometry {
    val slot = size.width / history.values.size.coerceAtLeast(1)
    val width = minOf(slot * TRACK_WIDTH_FRACTION, maxBarWidth)
    val tracks =
        history.values.indices.map { index ->
            val left = index * slot + (slot - width) / 2f
            Rect(left, 0f, left + width, size.height)
        }
    val domain = history.barDomain() ?: return DailyBarGeometry(tracks, history.values.map { null }, emptyList())
    val span = domain.endInclusive - domain.start

    fun y(value: Float): Float = if (span > 0f) size.height * (1f - (value - domain.start) / span) else size.height

    // Bars grow from zero (downwards for negative values) or, on a data range, from the bottom.
    val base = if (history.scale == HistoryScale.FROM_ZERO) y(0f) else size.height
    val fills =
        history.values.mapIndexed { index, value ->
            value?.let {
                val end = y(it).coerceAtLeast(0f)
                var top = minOf(base, end)
                var bottom = maxOf(base, end)
                if (bottom - top < minFillHeight) {
                    if (top + minFillHeight <=
                        size.height
                    ) {
                        bottom = top + minFillHeight
                    } else {
                        top = bottom - minFillHeight
                    }
                }
                Rect(tracks[index].left, top, tracks[index].right, bottom)
            }
        }
    val line = referencePoints(history.reference, size.width, { tracks[it].center.x }, ::y)
    return DailyBarGeometry(tracks, fills, line)
}

private fun UniversalMetricHistory.barDomain(): ClosedFloatingPointRange<Float>? {
    val bounds = reference.filterNotNull() + values.filterNotNull()
    if (bounds.isEmpty()) return null
    val low = bounds.min()
    val high = bounds.max()
    return when (scale) {
        HistoryScale.FROM_ZERO -> {
            val bottom = minOf(low, 0f)
            bottom..(fullScale.takeIf { it > 0f } ?: maxOf(high, 0f, bottom + minimumSpan))
        }
        HistoryScale.DATA_RANGE -> {
            val span = maxOf(high - low, minimumSpan)
            val bottom = (low + high - span) / 2f
            (bottom - span * DATA_RANGE_FLOOR_FRACTION)..(bottom + span)
        }
    }
}
