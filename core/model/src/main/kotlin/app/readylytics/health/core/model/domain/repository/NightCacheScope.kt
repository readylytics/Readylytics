package app.readylytics.health.core.model.domain.repository

import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.sync.ScoringRunContext

/**
 * A walk-forward's shared night cache together with the run identity its entries are stored under.
 *
 * Passed as one value because the parts are only correct together. A missing scope (null) means
 * "outside a walk-forward": the caller then reads the nights from the database.
 */
data class NightCacheScope(
    private val context: WalkForwardBaselineContext,
    private val sourceGeneration: Long,
    private val scoringSnapshotId: String,
) {
    /** Every sleep session the run loaded up front. */
    val sessions: List<SleepSession> get() = context.sessions

    val wakeRestingHrCache: WakeRestingHrCache get() = context.wakeRestingHrCache

    suspend fun nightValues(sessions: List<SleepSession>): Map<String, NightValues> =
        context.nightValuesForSessions(sessions, sourceGeneration, scoringSnapshotId)
}

/** This cache as seen by the run [runContext]. */
fun WalkForwardBaselineContext.scopedTo(runContext: ScoringRunContext): NightCacheScope =
    NightCacheScope(this, runContext.sourceGeneration, runContext.scoringSnapshotId)
