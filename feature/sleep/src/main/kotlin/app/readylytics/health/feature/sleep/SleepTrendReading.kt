package app.readylytics.health.feature.sleep

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.ui.components.ChartAxisScale
import app.readylytics.health.core.ui.components.TrendSlots
import app.readylytics.health.core.ui.components.exactScale
import app.readylytics.health.core.ui.components.trendAxisScale

/** Free time above and below the sleep windows, so none touches the edge of the panel. */
private const val WINDOW_MARGIN_HOURS = 0.75

/** Steps that keep the clock times on the axis on round hours. */
private val ClockHourSteps = sequenceOf(1.0, 2.0, 3.0, 4.0, 6.0, 12.0)

/**
 * One night, or the average night of one period. Times of day are hours after noon of the day before, which
 * keeps a night that crosses midnight in one piece.
 */
@Immutable
internal data class SleepTrendReading(
    val dayOffset: Int,
    val asleepAt: Float,
    val windowHours: Float,
    val hoursAsleep: Float,
) {
    val awakeAt: Float get() = asleepAt + windowHours
}

/** Every slot with a complete night. */
internal fun SleepTrendChartData.toReadings(slots: TrendSlots): Map<Int, SleepTrendReading> {
    val windows = slots.valuesOf(durationSpanPoints).associate { it.slot to it.value }
    val hoursAsleep = slots.valuesOf(actualDurationPoints).associate { it.slot to it.value }
    return slots
        .valuesOf(startOffsetPoints)
        .mapNotNull { (slot, asleepAt) ->
            val window = windows[slot] ?: return@mapNotNull null
            val asleep = hoursAsleep[slot] ?: return@mapNotNull null
            slot to SleepTrendReading(slots.dayOffsetOf(slot), asleepAt, window, asleep)
        }.toMap()
}

internal fun sleepWindowScale(readings: Collection<SleepTrendReading>): ChartAxisScale =
    exactScale(
        lowest = readings.minOf(SleepTrendReading::asleepAt) - WINDOW_MARGIN_HOURS,
        highest = readings.maxOf(SleepTrendReading::awakeAt) + WINDOW_MARGIN_HOURS,
        tickSteps = ClockHourSteps,
    )

internal fun sleepDurationScale(readings: Collection<SleepTrendReading>): ChartAxisScale =
    trendAxisScale(readings.map(SleepTrendReading::hoursAsleep))
