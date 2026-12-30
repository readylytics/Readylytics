package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.HealthConnectWindowTimeoutException
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.util.DiagnosticFields
import app.readylytics.health.core.model.domain.util.SyncStatus
import app.readylytics.health.core.model.domain.util.SyncStep
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.model.domain.util.timedSyncStep
import java.time.Clock
import java.time.Instant

/** Reads the recent Health Connect window into Room for [DailySyncUseCase]. */
internal class DailyIngestPhase(
    private val ingestionCoordinator: HealthIngestionCoordinator,
    private val clock: Clock,
) {
    /**
     * B′: splits the recent-window ingest into today's segment and the overnight back-day
     * reach-back so each gets its own read budget and the user-facing day completes (and scores)
     * before the denser back-day. Both segments stay inside the original [ingestStart, windowEnd)
     * range, so the current-day-only contract is unchanged; the full-range reconcile that follows
     * re-derives session links across the segment boundary (chunk-independent determinism).
     *
     * @return false when today's segment is too dense for a foreground sync.
     */
    suspend fun run(
        window: DailySyncWindow,
        prefs: UserPreferences,
        onProgress: ((phase: ResyncPhase, current: Int, total: Int) -> Unit)?,
    ): Boolean {
        try {
            clock.timedSyncStep(TAG, SyncStep.INGEST_TODAY) {
                ingestSegment(
                    window.todayMidnight,
                    window.windowEnd,
                    prefs,
                    windowBudgetMs = DEFAULT_DAILY_INGEST_BUDGET_MS,
                    onProgress = onProgress,
                )
            }
        } catch (e: HealthConnectWindowTimeoutException) {
            logE(TAG, e, DiagnosticFields(step = SyncStep.INGEST_TODAY, status = SyncStatus.DEFERRED)) {
                "Today's ingest deferred: window too dense"
            }
            return false
        }
        // Fix for Task 4 review Finding 1: today's segment succeeded, so this run's own
        // DAILY_SYNC chunk ids are now known -- purge every other DAILY_SYNC chunk (i.e.
        // every earlier day's staging) before the back-day segment stages a new one, so
        // staging never accumulates across days.
        ingestionCoordinator.clearStaleDailyStaging(
            keepChunkIds =
                setOf(
                    ScanIdentities.daily(window.todayMidnight).chunkId,
                    ScanIdentities.daily(window.ingestStart).chunkId,
                ),
        )
        try {
            clock.timedSyncStep(TAG, SyncStep.INGEST_BACK_DAY) {
                ingestSegment(
                    window.ingestStart,
                    window.todayMidnight,
                    prefs,
                    windowBudgetMs = BACK_DAY_INGEST_BUDGET_MS,
                    onProgress = onProgress,
                )
            }
        } catch (e: HealthConnectWindowTimeoutException) {
            logE(TAG, e, DiagnosticFields(step = SyncStep.INGEST_BACK_DAY, status = SyncStatus.DEFERRED)) {
                "Back-day ingest deferred; continuing with today's data"
            }
        }
        return true
    }

    private suspend fun ingestSegment(
        startMs: Instant,
        endMs: Instant,
        prefs: UserPreferences,
        windowBudgetMs: Long,
        onProgress: ((phase: ResyncPhase, current: Int, total: Int) -> Unit)?,
    ) {
        val scanIdentity = ScanIdentities.daily(startMs)
        try {
            ingestionCoordinator.ingestWindow(
                windowStart = startMs,
                windowEnd = endMs,
                prefs = prefs,
                scanIdentity = scanIdentity,
                resumeHrScan = false,
                resumeHrvScan = false,
                windowBudgetMs = windowBudgetMs,
                onProgress = onProgress,
            )
        } catch (e: HealthConnectWindowTimeoutException) {
            logE(TAG, e) {
                "Ingest segment $startMs..$endMs timed out; retrying with extended budget"
            }
            ingestionCoordinator.ingestWindow(
                windowStart = startMs,
                windowEnd = endMs,
                prefs = prefs,
                scanIdentity = scanIdentity,
                resumeHrScan = false,
                resumeHrvScan = false,
                windowBudgetMs = EXTENDED_DAILY_INGEST_BUDGET_MS,
                onProgress = onProgress,
            )
        }
    }

    private companion object {
        const val TAG = "DailySyncUseCase"
    }
}
