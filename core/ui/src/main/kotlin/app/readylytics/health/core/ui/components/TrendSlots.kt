package app.readylytics.health.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import app.readylytics.health.core.ui.common.ChartUtils
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.common.allBucketOffsets
import java.time.LocalDate
import java.time.ZoneId

/** The days a trend chart covers and how they are grouped. */
@Immutable
data class TrendPeriod(
    val startMs: Long,
    val days: Int,
    val granularity: TrendGranularity = TrendGranularity.DAILY,
) {
    /** One week is the only range with room for every weekday below the chart. */
    val isWeek: Boolean get() = days <= DAYS_PER_WEEK

    /** Whether there are few enough values to mark each of them: one week, or averages per period. */
    val marksEachValue: Boolean get() = isWeek || granularity != TrendGranularity.DAILY

    private companion object {
        const val DAYS_PER_WEEK = 7
    }
}

/** A value at a slot of the chart. */
@Immutable
data class SlotValue(
    val slot: Int,
    val value: Float,
)

/**
 * The evenly spaced x positions of a trend chart: one per day, or one per averaged period. Averages do
 * not use their real dates, because months at 180 days would leave only hairlines for columns.
 */
@Immutable
class TrendSlots internal constructor(
    val period: TrendPeriod,
    private val dayOffsets: List<Int>,
) {
    val count: Int get() = dayOffsets.size
    val last: Int get() = dayOffsets.lastIndex

    /** Null for a day that no slot stands for. */
    fun slotOf(dayOffset: Int): Int? = dayOffsets.binarySearch(dayOffset).takeIf { it >= 0 }

    /** The slot standing for the days [startDayOffset] until [endDayOffset]. */
    fun slotWithin(
        startDayOffset: Int,
        endDayOffset: Int,
    ): Int? = dayOffsets.indexOfFirst { it in startDayOffset until endDayOffset }.takeIf { it >= 0 }

    /** The day a slot stands for, or the middle day of an averaged period. */
    fun dayOffsetOf(slot: Int): Int = dayOffsets[slot.coerceIn(0, last)]

    fun valuesOf(points: List<DailyDataPoint>): List<SlotValue> =
        points
            .mapNotNull { point ->
                val value = point.value ?: return@mapNotNull null
                slotOf(point.dayOffset)?.let { SlotValue(it, value) }
            }.sortedBy(SlotValue::slot)
}

internal fun trendSlots(
    period: TrendPeriod,
    zoneId: ZoneId,
): TrendSlots {
    if (period.granularity == TrendGranularity.DAILY) return TrendSlots(period, List(period.days) { it })
    val start = ChartUtils.dayOffsetToLocalDate(0, period.startMs, zoneId)
    val end: LocalDate = start.plusDays(period.days - 1L)
    return TrendSlots(period, allBucketOffsets(period.granularity, start, end))
}

@Composable
fun rememberTrendSlots(period: TrendPeriod): TrendSlots {
    val zoneId = LocalScoringZone.current
    return remember(period, zoneId) { trendSlots(period, zoneId) }
}
