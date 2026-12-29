package app.readylytics.health.core.scoring.domain.calculation

/** Time spent in one heart rate zone, and its share of all counted time (0..1). */
data class HeartRateZoneShare(
    val durationMs: Long,
    val fraction: Float,
)

/** A longer gap between two samples means the sensor wasn't recording, so the gap counts towards no zone. */
const val MAX_ZONE_SEGMENT_MS: Long = 10 * 60 * 1000L

/**
 * Splits the time covered by [samples] over their zones. Each segment between two neighbouring samples
 * counts towards the zone of the earlier one. Expects [samples] in time order; segments that run backwards
 * or exceed [MAX_ZONE_SEGMENT_MS] are ignored. Empty when no time could be counted.
 */
fun <T> calculateZoneShares(
    samples: List<T>,
    timeMs: (T) -> Long,
    zone: (T) -> Int,
): Map<Int, HeartRateZoneShare> {
    val durationByZone = mutableMapOf<Int, Long>()
    samples.zipWithNext { current, next ->
        val segmentMs = timeMs(next) - timeMs(current)
        if (segmentMs in 0L..MAX_ZONE_SEGMENT_MS) {
            durationByZone.merge(zone(current), segmentMs, Long::plus)
        }
    }

    val totalMs = durationByZone.values.sum()
    if (totalMs <= 0L) return emptyMap()
    return durationByZone.mapValues { (_, durationMs) ->
        HeartRateZoneShare(durationMs = durationMs, fraction = durationMs.toFloat() / totalMs.toFloat())
    }
}
