package app.readylytics.health.core.ui.components

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.RangePosition
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.model.domain.model.needsAttention
import app.readylytics.health.core.model.domain.model.normalRange
import app.readylytics.health.core.model.domain.model.positionOf
import app.readylytics.health.core.model.domain.model.toMetricStatus
import app.readylytics.health.core.model.domain.model.zoneOf

/** One value of a trend with its judgement, ready to be shown in the header. */
@Immutable
internal data class TrendReading(
    val slot: Int,
    val value: Float,
    val reference: Float?,
    val status: MetricStatus?,
    val normalRange: ZoneBand?,
) {
    val rangePosition: RangePosition? get() = normalRange?.positionOf(value)
}

@Immutable
internal class TrendReadings(
    val all: List<TrendReading>,
) {
    private val bySlot = all.associateBy(TrendReading::slot)
    val latestSlot: Int? = all.lastOrNull()?.slot

    /** Slots whose value is worth pointing out. */
    val attention: Map<Int, MetricStatus> =
        all.mapNotNull { reading -> reading.status?.takeIf { it.needsAttention }?.let { reading.slot to it } }.toMap()

    fun at(slot: Int?): TrendReading? = bySlot[slot]
}

internal fun TrendChartData.toReadings(slots: TrendSlots): TrendReadings =
    TrendReadings(slots.valuesOf(points).map { readingOf(it, slots.dayOffsetOf(it.slot)) })

private fun TrendChartData.readingOf(
    slotValue: SlotValue,
    dayOffset: Int,
): TrendReading {
    val bands = zones?.bandsAt(dayOffset).orEmpty()
    return TrendReading(
        slot = slotValue.slot,
        value = slotValue.value,
        reference = reference?.valueAt(dayOffset),
        status = bands.zoneOf(slotValue.value)?.toMetricStatus(),
        normalRange = zones?.let { bands.normalRange(it.basis) },
    )
}

internal fun TrendChartData.axisScale(
    readings: TrendReadings,
    decimalPlaces: Int,
): ChartAxisScale =
    trendAxisScale(
        values = readings.all.map(TrendReading::value),
        companions =
            readings.all.flatMap { reading ->
                listOfNotNull(
                    reading.reference?.toDouble(),
                    reading.normalRange?.lowerBound,
                    reading.normalRange?.upperBound,
                )
            },
        alwaysShown = alwaysShown,
        typicalSpread = readings.at(readings.latestSlot)?.normalRange?.finiteSpan(),
        decimalPlaces = decimalPlaces,
    )

private fun ZoneBand.finiteSpan(): Double? = (upperBound - lowerBound).takeIf(Double::isFinite)
