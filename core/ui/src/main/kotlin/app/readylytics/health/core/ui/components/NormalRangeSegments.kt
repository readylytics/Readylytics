package app.readylytics.health.core.ui.components

import app.readylytics.health.core.model.domain.model.BucketZoneBands
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.model.domain.model.normalRange

/** The normal range at one slot. */
internal data class RangePoint(
    val slot: Int,
    val band: ZoneBand,
)

/** An unbroken piece of the normal range from [start] to [end]; infinite where it runs off the chart. */
internal data class RangeSegment(
    val start: Double,
    val end: Double,
    val points: List<RangePoint>,
)

private const val HALF_SLOT = 0.5

/**
 * Splits the normal range of these zones into drawable pieces. A range that follows the baseline breaks
 * where a period has no baseline, so the chart never suggests a range that was not measured.
 */
internal fun TrendZones.normalRangeSegments(slots: TrendSlots): List<RangeSegment> {
    val runs =
        if (perBucket.isEmpty()) {
            listOfNotNull(constantRange(slots))
        } else {
            perBucket.mapNotNull { rangePointOf(it, slots) }.neighbouringRuns()
        }
    return runs.map { segmentOf(it, slots) }
}

private fun TrendZones.constantRange(slots: TrendSlots): List<RangePoint>? =
    bands.normalRange(basis)?.let { listOf(RangePoint(0, it), RangePoint(slots.last, it)) }

private fun TrendZones.rangePointOf(
    bucket: BucketZoneBands,
    slots: TrendSlots,
): RangePoint? {
    val slot = slots.slotWithin(bucket.startDayOffset, bucket.endDayOffset) ?: return null
    return bucket.bands.normalRange(basis)?.let { RangePoint(slot, it) }
}

private fun List<RangePoint>.neighbouringRuns(): List<List<RangePoint>> =
    fold(mutableListOf<MutableList<RangePoint>>()) { runs, point ->
        val current = runs.lastOrNull()
        if (current != null && current.last().slot + 1 == point.slot) current += point else runs += mutableListOf(point)
        runs
    }

private fun segmentOf(
    points: List<RangePoint>,
    slots: TrendSlots,
): RangeSegment =
    RangeSegment(
        start = if (points.first().slot == 0) Double.NEGATIVE_INFINITY else points.first().slot - HALF_SLOT,
        end = if (points.last().slot == slots.last) Double.POSITIVE_INFINITY else points.last().slot + HALF_SLOT,
        points = points,
    )
