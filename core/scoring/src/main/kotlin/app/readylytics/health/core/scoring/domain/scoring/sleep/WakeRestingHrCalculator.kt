package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.model.HeartRateRecord
import app.readylytics.health.core.model.domain.model.RecordType
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.WakeRestingHrCache
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.scoring.domain.util.medianOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** The core (overnight) sleep's own start and end, and the day it is scored on. Never a nap's. */
data class CoreSleepSpan(
    val startMs: Long,
    val endMs: Long,
    val scoreDay: LocalDate,
)

/**
 * Resting HR around waking: the median heart rate in a short window around the end of the core
 * sleep (see [RestingHrWindow] for the bounds).
 *
 * There is deliberately no fallback to the sleeping HR when the window holds too little data: the
 * two are different measures, and mixing them would put a false step into the trend and baseline.
 */
@Singleton
class WakeRestingHrCalculator
    @Inject
    constructor(
        private val scoringHistoryRepository: ScoringHistoryRepository,
    ) {
        suspend fun calculate(
            core: CoreSleepSpan,
            window: RestingHrWindow,
            zoneId: ZoneId,
            cache: WakeRestingHrCache? = null,
        ): Int? {
            // The day of waking, not core.scoreDay: a sleep that starts before the evening cutoff is scored
            // on its start date and can end after that day is over.
            val wakeDayEndMs =
                Instant
                    .ofEpochMilli(core.endMs)
                    .atZone(zoneId)
                    .toLocalDate()
                    .plusDays(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
            val startMs = maxOf(core.endMs - window.beforeMinutes * MILLIS_PER_MINUTE, core.startMs)
            val endMs = minOf(core.endMs + window.afterMinutes * MILLIS_PER_MINUTE, wakeDayEndMs)
            return when {
                endMs <= startMs -> null
                cache == null -> load(startMs, endMs)
                else -> cache.getOrLoad(startMs, endMs) { load(startMs, endMs) }
            }
        }

        private suspend fun load(
            startMs: Long,
            endMs: Long,
        ): Int? = wakeRestingHr(scoringHistoryRepository.getHeartRateRecordsByTimeRange(startMs, endMs), startMs, endMs)
    }

/**
 * Median of the per-minute means of [records] inside `[startMs, endMs)`, or null below
 * [MIN_MINUTES_WITH_DATA] minutes of data.
 *
 * Averaging per minute first keeps a densely sampled stretch (many trackers sample faster once the
 * user moves) from outweighing the calm minutes, and makes raw samples and the per-minute rollups
 * of older data agree. Exercise samples are dropped, so a workout right after waking cannot count.
 */
internal fun wakeRestingHr(
    records: List<HeartRateRecord>,
    startMs: Long,
    endMs: Long,
): Int? {
    val minuteMeans =
        records
            .filter { record ->
                record.timestampMs in startMs until endMs &&
                    record.recordType != RecordType.EXERCISE.name &&
                    record.beatsPerMinute in PLAUSIBLE_BPM
            }.groupBy { Math.floorDiv(it.timestampMs, MILLIS_PER_MINUTE) }
            .map { (_, samples) -> samples.map { it.beatsPerMinute }.average().toFloat() }
    return minuteMeans
        .takeIf { it.size >= MIN_MINUTES_WITH_DATA }
        ?.medianOrNull()
        ?.roundToInt()
}

private const val MILLIS_PER_MINUTE = 60_000L
private const val MIN_MINUTES_WITH_DATA = 3
private val PLAUSIBLE_BPM = ScoringConstants.MIN_VALID_SLEEP_RHR.toInt()..ScoringConstants.MAX_VALID_SLEEP_RHR.toInt()
