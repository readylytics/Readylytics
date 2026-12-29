package app.readylytics.health.core.scoring.domain.calculation

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Average of one day's readings. [dayOffset] counts days from the start of the requested range. */
data class DailyAverage(
    val dayOffset: Int,
    val average: Float,
)

/**
 * Averages [records] per calendar day in [zoneId], ordered by day. Days without a record are left out.
 * The average is not rounded or truncated.
 */
fun <T> averageByDay(
    records: List<T>,
    startDate: LocalDate,
    zoneId: ZoneId,
    time: (T) -> Instant,
    value: (T) -> Double,
): List<DailyAverage> =
    records
        .groupBy { record -> ChronoUnit.DAYS.between(startDate, time(record).atZone(zoneId).toLocalDate()).toInt() }
        .map { (dayOffset, dayRecords) -> DailyAverage(dayOffset, dayRecords.map(value).average().toFloat()) }
        .sortedBy { it.dayOffset }
