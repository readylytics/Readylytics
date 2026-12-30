package app.readylytics.health.core.database.data.repository

import app.readylytics.health.core.database.data.mapper.DailySummaryMapper
import app.readylytics.health.core.database.data.mapper.ScoringWorkoutMapper
import app.readylytics.health.core.database.data.mapper.SleepSessionMapper
import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.SleepSessionDao
import app.readylytics.health.core.databaseschema.data.local.dao.WorkoutDao
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.repository.DayPublicationHandle
import app.readylytics.health.core.model.domain.repository.FatigueWorkoutInput
import app.readylytics.health.core.model.domain.repository.ScoringDayStore
import app.readylytics.health.core.model.domain.repository.TransactionRunner
import app.readylytics.health.core.model.domain.scoring.DayAssembly
import app.readylytics.health.core.model.domain.scoring.ScoringWorkout
import app.readylytics.health.core.model.domain.scoring.WorkoutModelTrimpUpdate
import app.readylytics.health.core.model.domain.scoring.summaryOrNull
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScoringDayDataLoader
    @Inject
    constructor(
        private val workoutDao: WorkoutDao,
        private val sleepSessionDao: SleepSessionDao,
        private val dailySummaryDao: DailySummaryDao,
        private val transactionRunner: TransactionRunner? = null,
        private val dirtySummaryPublisher: DirtySummaryPublisher? = null,
    ) : ScoringDayStore {
        override suspend fun captureDayPublication(day: LocalDate): DayPublicationHandle? =
            dirtySummaryPublisher?.captureDay(day)

        // from processWorkouts L298
        override suspend fun loadWorkouts(
            dayMidnightMs: Long,
            nextDayMidnightMs: Long,
        ): List<ScoringWorkout> =
            workoutDao.getWorkoutsInRange(dayMidnightMs, nextDayMidnightMs).map(ScoringWorkoutMapper::toDomain)

        // from resolveSleepAggregation L682
        override suspend fun loadOverlappingSessions(
            fetchStartMs: Long,
            fetchEndMs: Long,
        ): List<SleepSession> =
            sleepSessionDao.getOverlapping(fetchStartMs, fetchEndMs).map(SleepSessionMapper::toDomain)

        // from computeDailySummary L197
        override suspend fun loadSessionEndingInRange(
            dayMidnightMs: Long,
            nextDayMidnightMs: Long,
        ): SleepSession? =
            sleepSessionDao
                .getSessionEndingInRange(dayMidnightMs, nextDayMidnightMs)
                ?.let(SleepSessionMapper::toDomain)

        // from single-day residual-fatigue fallback
        override suspend fun loadCanonicalFatigueInputsThrough(evaluationTimeMs: Long): List<FatigueWorkoutInput> =
            workoutDao.getCanonicalFatigueInputsThrough(evaluationTimeMs)

        // from fetchWalkForwardFatigueContext
        override suspend fun loadCanonicalFatigueSeed(startBeforeMs: Long): List<FatigueWorkoutInput> =
            workoutDao.getCanonicalFatigueSeed(startBeforeMs)

        override suspend fun loadUnbackfilledCountBefore(
            retentionStartMs: Long,
            startBeforeMs: Long,
        ): Int = workoutDao.countUnbackfilledBefore(retentionStartMs, startBeforeMs)

        override suspend fun loadUnbackfilledCountThrough(
            retentionStartMs: Long,
            evaluationTimeMs: Long,
        ): Int = workoutDao.countUnbackfilledThrough(retentionStartMs, evaluationTimeMs)

        // from persist L626
        override suspend fun persistDailySummary(
            summary: DailySummary,
            zoneId: ZoneId,
        ) {
            dailySummaryDao.upsert(DailySummaryMapper.toEntity(summary, zoneId))
        }

        /**
         * C3 (WP-13): gates persisting on [assembly] having produced a genuine candidate.
         * [DayAssembly.Unavailable] is a deliberate no-op -- no write happens, and whatever was
         * previously persisted for this day is left entirely untouched. Returns whether a write
         * happened, so the caller can tell "no candidate this pass" apart from "persisted successfully."
         */
        override suspend fun persistDayAssembly(
            assembly: DayAssembly,
            zoneId: ZoneId,
            updates: List<WorkoutModelTrimpUpdate>,
            publication: DayPublicationHandle?,
        ): Boolean {
            val summary = assembly.summaryOrNull() ?: return false
            val persistAction: suspend () -> Unit = {
                persistDailySummary(summary, zoneId)
                workoutDao.persistModelTrimp(updates)
            }
            return if (dirtySummaryPublisher != null) {
                val captured =
                    requireNotNull(publication as? DirtySummaryPublisher.DayPublication) {
                        "Capture publication before computing the day"
                    }
                require(captured.day == summary.date)
                dirtySummaryPublisher.publishDay(captured, persistAction)
            } else {
                if (transactionRunner != null) {
                    transactionRunner.runInTransaction { persistAction() }
                } else {
                    persistAction()
                }
                true
            }
        }
    }

/**
 * Re-reads the stored rows inside the caller's transaction, so every column scoring does not know
 * about is written back unchanged.
 */
private suspend fun WorkoutDao.persistModelTrimp(updates: List<WorkoutModelTrimpUpdate>) {
    if (updates.isEmpty()) return
    val updateMap = updates.associateBy { it.workoutId }
    upsertAll(
        getByIds(updateMap.keys.toList()).map { workout ->
            val update = updateMap.getValue(workout.id)
            workout.copy(
                modelTrimp = update.modelTrimp,
                modelTrimpQuality = update.quality.name,
                modelTrimpSourceRevision = update.sourceRevision,
                modelTrimpSnapshotId = update.scoringSnapshotId,
                modelTrimpAlgorithmRevision = update.algorithmRevision,
            )
        },
    )
}
