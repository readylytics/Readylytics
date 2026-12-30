package app.readylytics.health.core.model.domain.repository

import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.util.SyncStep
import app.readylytics.health.core.model.domain.util.timedScoringStep
import java.time.LocalDate
import java.time.ZoneId

/**
 * Key for run-local derived sleep night values, bound to the immutable run's
 * source generation and scoring snapshot.
 */
data class NightCacheKey(
    val sessionId: String,
    val sourceGeneration: Long,
    val scoringSnapshotId: String,
)

/**
 * Derived per-night metrics used by sleep baseline calculations (RHR percentile nadir,
 * average RHR, and RMSSD samples).
 */
data class NightValues(
    val orderedBpm: List<Int>,
    val averageBpm: Int?,
    val rmssdSamples: List<Float> = emptyList(),
) {
    fun getPercentileValue(percentile: Int): Int? {
        if (orderedBpm.isEmpty()) return null
        val index =
            Math.round((percentile / 100.0) * (orderedBpm.size - 1)).toInt().coerceIn(0, orderedBpm.size - 1)
        return orderedBpm[index]
    }
}

/**
 * PERF-002/WP-22: sleep sessions covering the widest RHR/HRV baseline lookback (56 days), fetched
 * once for the duration of one walk-forward (daily sync or resync recompute) and shared across
 * every day it recomputes, instead of each day independently re-querying its own 30- or 56-day
 * lookback window.
 *
 * Holds a run-owned in-memory cache of derived [NightValues] keyed by [NightCacheKey]
 * (sessionId, sourceGeneration, scoringSnapshotId), and the run's eligible-sleep-day counts.
 *
 * @param maturityEndDays every `endDay` this run will pass to [eligibleSleepDaysThrough], so one
 * full-history scan can answer all of them.
 */
class WalkForwardBaselineContext(
    val sessions: List<SleepSession>,
    private val scoringHistoryRepository: ScoringHistoryRepository? = null,
    val sourceGeneration: Long = 0L,
    val scoringSnapshotId: String = "",
    private val maturityEndDays: List<LocalDate> = emptyList(),
) {
    /** Wake-up resting HR per night; a recompute never writes the samples it is derived from. */
    val wakeRestingHrCache = WakeRestingHrCache()

    private val nightlyValues = mutableMapOf<NightCacheKey, NightValues>()
    private val eligibleSleepDays = mutableMapOf<LocalDate, Int?>()
    private var maturityEndDaysLoaded = false

    fun cachedCount(): Int = nightlyValues.size

    fun getCached(
        session: SleepSession,
        sourceGen: Long = sourceGeneration,
        snapshotId: String = scoringSnapshotId,
    ): NightValues? = nightlyValues[NightCacheKey(session.id, sourceGen, snapshotId)]

    suspend fun nightValues(
        session: SleepSession,
        sourceGen: Long = sourceGeneration,
        snapshotId: String = scoringSnapshotId,
    ): NightValues {
        val key = NightCacheKey(session.id, sourceGen, snapshotId)
        val cached = nightlyValues[key]
        if (cached != null) return cached

        val repo =
            checkNotNull(scoringHistoryRepository) {
                "ScoringHistoryRepository required to derive night values"
            }
        val hrProjection = repo.getSleepHrProjectionForSessions(listOf(session.id))
        val avgHrMap = repo.getAvgSleepHrForSessions(listOf(session.id))
        val rmssdMap = repo.getSleepRmssdForSessionsMap(listOf(session.id))

        val values =
            NightValues(
                orderedBpm = hrProjection.map { it.beatsPerMinute },
                averageBpm = avgHrMap[session.id],
                rmssdSamples = rmssdMap[session.id].orEmpty(),
            )
        nightlyValues[key] = values
        return values
    }

    suspend fun nightValuesForSessions(
        targetSessions: List<SleepSession>,
        sourceGen: Long = sourceGeneration,
        snapshotId: String = scoringSnapshotId,
    ): Map<String, NightValues> {
        val result = mutableMapOf<String, NightValues>()
        val missing = mutableListOf<SleepSession>()
        for (session in targetSessions) {
            val key = NightCacheKey(session.id, sourceGen, snapshotId)
            val cached = nightlyValues[key]
            if (cached != null) {
                result[session.id] = cached
            } else {
                missing.add(session)
            }
        }
        if (missing.isNotEmpty()) {
            val repo =
                checkNotNull(scoringHistoryRepository) {
                    "ScoringHistoryRepository required to derive night values"
                }
            val missingIds = missing.map { it.id }
            timedScoringStep(TAG, SyncStep.NIGHT_HISTORY, minDurationMs = SLOW_NIGHT_LOAD_MS) {
                val hrProjection = repo.getSleepHrProjectionForSessions(missingIds).groupBy { it.sessionId }
                val avgHrMap = repo.getAvgSleepHrForSessions(missingIds)
                val rmssdMap = repo.getSleepRmssdForSessionsMap(missingIds)

                for (session in missing) {
                    val key = NightCacheKey(session.id, sourceGen, snapshotId)
                    val values =
                        NightValues(
                            orderedBpm = hrProjection[session.id].orEmpty().map { it.beatsPerMinute },
                            averageBpm = avgHrMap[session.id],
                            rmssdSamples = rmssdMap[session.id].orEmpty(),
                        )
                    nightlyValues[key] = values
                    result[session.id] = values
                }
            }
        }
        return result
    }

    /**
     * [ScoringHistoryRepository.countEligibleSleepDaysThrough], scanned once per run instead of on
     * every call. The scan reads every retained night's heart rate and HRV, none of which a
     * recompute writes, so its result cannot change while the run lasts.
     */
    suspend fun eligibleSleepDaysThrough(
        repository: ScoringHistoryRepository,
        endDay: LocalDate,
        zoneId: ZoneId,
    ): Int? {
        if (!maturityEndDaysLoaded && endDay in maturityEndDays) {
            val counts =
                timedScoringStep(TAG, SyncStep.ELIGIBLE_NIGHTS) {
                    repository.countEligibleSleepDaysThroughBatch(maturityEndDays, zoneId)
                }
            // The batch reports 0, not null, for a day that precedes all sleep data when a later
            // requested day has some. Leave those to the single-day query below, which keeps
            // "unknown" distinct from "none".
            counts.filterValues { it != 0 }.forEach { (day, count) -> eligibleSleepDays[day] = count }
            maturityEndDaysLoaded = true
        }
        if (endDay !in eligibleSleepDays) {
            eligibleSleepDays[endDay] = repository.countEligibleSleepDaysThrough(endDay, zoneId)
        }
        return eligibleSleepDays[endDay]
    }

    private companion object {
        const val TAG = "WalkForwardBaselineContext"

        // A resync loads one new night per day; only slow loads are worth a log line.
        const val SLOW_NIGHT_LOAD_MS = 100
    }
}
