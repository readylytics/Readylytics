package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.SyncResultCodes
import app.readylytics.health.core.model.domain.repository.HealthConnectReadBlockedException
import app.readylytics.health.core.model.domain.util.logW
import app.readylytics.health.core.scoring.domain.recompute.DailyRecomputeSupport
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.heartrate.ZoneThresholds
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionRevokedException
import app.readylytics.health.core.model.domain.repository.WalDiagnostics
import app.readylytics.health.core.scoring.domain.scoring.RasSourceModeBootstrapUseCase
import app.readylytics.health.core.model.domain.sync.*
import app.readylytics.health.core.model.domain.util.DiagnosticFields
import app.readylytics.health.core.model.domain.util.SyncStatus
import app.readylytics.health.core.model.domain.util.SyncStep
import app.readylytics.health.core.model.domain.util.logSyncOutcome
import app.readylytics.health.core.model.domain.util.logD
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.model.domain.util.logI
import app.readylytics.health.core.model.domain.util.timedSyncStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Foreground daily sync / recalculation over a recent window. Re-reads the recent Health Connect
 * window, reconciles HR/HRV session linkage, then walk-forward recomputes each day's scores via the
 * unchanged scoring-engine formulas. Serialized against the historical resync by the shared
 * the application-wide [HealthMutationCoordinator] — callers must invoke this under that coordinator.
 */
@Singleton
class DailySyncUseCase
    @Inject
    constructor(
        private val settingsRepo: SettingsRepository,
        private val rasSourceModeBootstrapUseCase: RasSourceModeBootstrapUseCase,
        private val recomputeSupport: DailyRecomputeSupport,
        private val walDiagnostics: WalDiagnostics,
        private val ingestion: DailySyncIngestionCollaborators,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val clock: Clock,
        dirtyRangeStore: DirtyRangeStore,
    ) {
        private val changeSynchronizer = ingestion.changeSynchronizer
        private val changeDrain = DailyChangeDrain(changeSynchronizer, dirtyRangeStore)
        private val ingestPhase = DailyIngestPhase(ingestion.ingestionCoordinator, clock)
        private val recomputePhase =
            DailyRecomputePhase(recomputeSupport, ingestion.stepCountFetcher, ingestion.healthIngestionStore, clock)

        /**
         * @param onProgress optional reactive hook invoked as the walk-forward recompute advances,
         *   reporting (phase, current, total) so the UI can surface progress instead of a silent
         *   spinner. Invoked off the main thread. Unlike the historical resync, daily sync's HR/HRV
         *   page ingest has no real page count up front, so it reports [ResyncPhase.INGEST] with an
         *   indeterminate `total = 0`; it also reports [ResyncPhase.RECONCILE] (indeterminate, once)
         *   before finally reporting determinate [ResyncPhase.RECOMPUTE] progress across the
         *   walk-forward.
         */
        suspend fun run(
            windowDays: Int,
            onProgress: ((phase: ResyncPhase, current: Int, total: Int) -> Unit)?,
        ): Result<Unit> =
            withContext(ioDispatcher) {
                val startedAtMs = clock.millis()
                try {
                    logI(TAG, DiagnosticFields(status = SyncStatus.STARTED)) {
                        "Starting sync (window=$windowDays days)..."
                    }
                    syncWindow(windowDays, onProgress)
                        .also { clock.logSyncOutcome(TAG, statusOf(it), startedAtMs) }
                } catch (e: CancellationException) {
                    // Logged so an interrupted sync can be told apart from one that hangs.
                    logI(TAG, DiagnosticFields(status = SyncStatus.CANCELLED)) { "Sync cancelled" }
                    throw e
                } catch (e: HealthConnectPermissionRevokedException) {
                    // Rethrow (rather than flattening to SYNC_ERROR below) so ForegroundSyncController
                    // can route the user to the permission-recovery flow instead of a generic failure.
                    logE(TAG, fields = DiagnosticFields(status = SyncStatus.PERMISSION_LOST)) {
                        "Sync stopped by Health Connect permission failure: ${e.message}"
                    }
                    throw e
                } catch (e: HealthConnectReadBlockedException) {
                    // Nothing was committed: tokens and lastSyncTimestamp stay, so the next sync
                    // covers the same range again.
                    logW(TAG, e, DiagnosticFields(status = SyncStatus.DEFERRED)) {
                        "Sync deferred: Health Connect refuses reads while the app is in the background"
                    }
                    Result.failure(
                        "Health Connect refused a background read",
                        HealthConnectReadBlockedException.RESULT_CODE,
                    )
                } catch (e: Exception) {
                    logE(TAG, e, DiagnosticFields(status = SyncStatus.FAILED)) { "Sync failed" }
                    Result.failure("Sync failed", "SYNC_ERROR")
                }
            }

        private fun statusOf(result: Result<Unit>): SyncStatus =
            when ((result as? Result.Failure)?.code) {
                null -> SyncStatus.COMPLETED
                SyncResultCodes.REQUIRES_HISTORICAL_RESYNC -> SyncStatus.HISTORICAL_RESYNC_REQUIRED
                SyncResultCodes.DEFERRED_DAILY_SYNC -> SyncStatus.DEFERRED
                "SYNC_PARTIAL_FAILURE" -> SyncStatus.PARTIAL_FAILURE
                else -> SyncStatus.FAILED
            }

        private suspend fun syncWindow(
            windowDays: Int,
            onProgress: ((phase: ResyncPhase, current: Int, total: Int) -> Unit)?,
        ): Result<Unit> {
            val prefs = resolvePreferences()

            // Resolve day boundaries via the stored scoring timezone (falls back to the
            // device zone when un-seeded) so the recompute window stays aligned with the
            // scoring engine even if the device timezone changes.
            val runContext = ScoringRunContext.capture(prefs, clock.instant())
            val drained =
                clock.timedSyncStep(TAG, SyncStep.CHANGES) { changeDrain.drain(prefs, runContext.today) }
            return when (drained) {
                is Result.Failure -> drained
                is Result.Success -> syncDrainedWindow(windowDays, drained.data, prefs, runContext, onProgress)
            }
        }

        private suspend fun syncDrainedWindow(
            windowDays: Int,
            changes: DrainedChanges,
            prefs: UserPreferences,
            runContext: ScoringRunContext,
            onProgress: ((phase: ResyncPhase, current: Int, total: Int) -> Unit)?,
        ): Result<Unit> {
            val window = DailySyncWindow.plan(windowDays, changes.affectedDates, prefs, runContext)
            if (!ingestPhase.run(window, prefs, onProgress)) {
                return Result.failure(
                    "Today's Health Connect data too dense for foreground sync",
                    SyncResultCodes.DEFERRED_DAILY_SYNC,
                )
            }

            onProgress?.invoke(ResyncPhase.RECONCILE, 0, 0)
            clock.timedSyncStep(TAG, SyncStep.RECONCILE) { reconcileSessionLinks(window, prefs) }

            val failedDays = recomputePhase.run(window, prefs, runContext, onProgress)
            logD("HealthSync.Wal") { "WAL file size: ${walDiagnostics.walFileSizeInfo()}" }
            // The data is stored and every failed day is journaled, so its tokens are committed even
            // then: holding them back would only re-read the same changes on every later sync.
            val committed = commitOrEscalate(window, changes)
            return if (failedDays > 0 && committed.isSuccess) {
                Result.failure("One or more daily summaries failed", "SYNC_PARTIAL_FAILURE")
            } else {
                committed
            }
        }

        private suspend fun resolvePreferences(): UserPreferences {
            // Migrate any legacy global "primary device" into the per-data-type map.
            settingsRepo.migrateDeviceSelectionIfNeeded()
            // One-time bootstrap of rasSourceMode for existing users (no-op after first run).
            rasSourceModeBootstrapUseCase()
            recomputeSupport.refreshAutoMaxHr(settingsRepo.userPreferences.first())
            // Re-fetch preferences in case they were updated by refreshAutoMaxHr
            return settingsRepo.userPreferences.first()
        }

        private suspend fun reconcileSessionLinks(
            window: DailySyncWindow,
            prefs: UserPreferences,
        ) {
            ingestion.sessionLinkReconciler.reconcile(
                startMs = window.ingestStart.toEpochMilli(),
                endMs = window.windowEnd.toEpochMilli() - 1,
                zoneThresholds =
                    ZoneThresholds.create(
                        prefs.zone1MinBpm,
                        prefs.zone1MaxBpm,
                        prefs.zone2MaxBpm,
                        prefs.zone3MaxBpm,
                        prefs.zone4MaxBpm,
                    ),
            )
        }

        private suspend fun commitOrEscalate(
            window: DailySyncWindow,
            changes: DrainedChanges,
        ): Result<Unit> {
            if (window.requiresHistoricalResync) {
                // An out-of-window affected date older than inlineFloor is NOT covered by
                // this run's walk-forward recompute above, and nothing else durably
                // tickets it here -- so the candidate tokens must stay uncommitted. The
                // REQUIRES_HISTORICAL_RESYNC escalation is what covers it instead: the
                // caller's resync re-derives everything from scratch, tokens included.
                val staleDates =
                    window.outOfWindowAffected
                        .filter { it.isBefore(window.inlineFloor) }
                        .sorted()
                        .take(MAX_REPORTED_DATES)
                return Result.failure(
                    "Requires historical resync: Health Connect changes before ${window.inlineFloor} on $staleDates",
                    SyncResultCodes.REQUIRES_HISTORICAL_RESYNC,
                )
            }
            // Every affected date was covered by the walk-forward recompute just run,
            // so the candidate tokens are now safe to commit.
            changeSynchronizer.commitTokens(changes.nextTokens, changes.nextIntervalTokens)
            settingsRepo.updateLastSyncTimestamp(clock.millis())
            return Result.success(Unit)
        }

        private companion object {
            const val TAG = "DailySyncUseCase"
        }
    }
