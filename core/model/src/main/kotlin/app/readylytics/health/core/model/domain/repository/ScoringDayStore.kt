package app.readylytics.health.core.model.domain.repository

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.scoring.DayAssembly
import app.readylytics.health.core.model.domain.scoring.ScoringWorkout
import app.readylytics.health.core.model.domain.scoring.WorkoutModelTrimpUpdate
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the store looked like before a day's inputs were read. Opaque to scoring: it is captured
 * first and handed back on save, so the store can refuse a result computed from outdated inputs.
 */
interface DayPublicationHandle

/** Reads the inputs for scoring one day and saves its result. */
interface ScoringDayStore {
    /** Call before reading any input of [day]. `null` when the store does not track publications. */
    suspend fun captureDayPublication(day: LocalDate): DayPublicationHandle?

    suspend fun loadWorkouts(
        dayMidnightMs: Long,
        nextDayMidnightMs: Long,
    ): List<ScoringWorkout>

    suspend fun loadOverlappingSessions(
        fetchStartMs: Long,
        fetchEndMs: Long,
    ): List<SleepSession>

    suspend fun loadSessionEndingInRange(
        dayMidnightMs: Long,
        nextDayMidnightMs: Long,
    ): SleepSession?

    suspend fun loadCanonicalFatigueInputsThrough(evaluationTimeMs: Long): List<FatigueWorkoutInput>

    suspend fun loadCanonicalFatigueSeed(startBeforeMs: Long): List<FatigueWorkoutInput>

    suspend fun loadUnbackfilledCountBefore(
        retentionStartMs: Long,
        startBeforeMs: Long,
    ): Int

    suspend fun loadUnbackfilledCountThrough(
        retentionStartMs: Long,
        evaluationTimeMs: Long,
    ): Int

    suspend fun persistDailySummary(
        summary: DailySummary,
        zoneId: ZoneId,
    )

    /**
     * Saves the summary and the model TRIMP [updates] in one transaction. Returns `false` and writes
     * nothing when [assembly] has no summary, or when the inputs changed since [publication] was
     * captured.
     */
    suspend fun persistDayAssembly(
        assembly: DayAssembly,
        zoneId: ZoneId,
        updates: List<WorkoutModelTrimpUpdate>,
        publication: DayPublicationHandle? = null,
    ): Boolean
}
