package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.repository.HealthConnectReadBlockedException
import app.readylytics.health.core.scoring.domain.scoring.components.Phase

import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.model.getOrThrow
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.SyncPreference
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.sync.*
import app.readylytics.health.core.model.domain.util.DiagnosticFields
import app.readylytics.health.core.model.domain.util.SyncStatus
import app.readylytics.health.core.model.domain.util.logD
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.model.domain.util.logI
import app.readylytics.health.core.model.workers.WorkerScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.sync.Mutex
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class ForegroundSyncController
    @Inject
    constructor(
        private val settingsRepo: SettingsRepository,
        private val syncUseCase: HealthSyncUseCase,
        private val workerScheduler: Provider<WorkerScheduler>,
        private val clock: Clock,
    ) : ForegroundSyncGateway {
        private val syncMutex = Mutex()

        private val _syncCompletedEvent =
            MutableSharedFlow<Unit>(
                extraBufferCapacity = 1,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        override val syncCompletedEvent: SharedFlow<Unit> = _syncCompletedEvent.asSharedFlow()

        private val backgroundRunFailed =
            MutableSharedFlow<Unit>(
                extraBufferCapacity = 1,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )

        private val _isSyncing = MutableStateFlow(false)
        override val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

        // Phase-tagged resync progress (INGEST/PRUNE/RECONCILE/RECOMPUTE); null when no resync is running.
        private val _recalcProgress = MutableStateFlow<RecalcProgress?>(null)
        override val recalcProgress: StateFlow<RecalcProgress?> = _recalcProgress.asStateFlow()

        override suspend fun evaluateAndSync() {
            logD("ForegroundSyncController") { "evaluateAndSync called" }
            val prefs = settingsRepo.userPreferences.first()
            when (prefs.syncPreference) {
                SyncPreference.NEVER -> {
                    logI(
                        "ForegroundSyncController",
                        DiagnosticFields(status = SyncStatus.SKIPPED),
                    ) { "Sync disabled by user preference" }
                    return
                }
                SyncPreference.ALWAYS -> {
                    logD(
                        "ForegroundSyncController",
                    ) { "Sync type: ALWAYS" }
                    runCappedCatchUpSync(prefs)
                }
                SyncPreference.BY_TIME -> {
                    val intervalMs = prefs.syncIntervalHours * 3_600_000L
                    val timeSinceLast = clock.millis() - prefs.lastSyncTimestamp
                    logD("ForegroundSyncController") {
                        "Sync type: BY_TIME. Time since last: ${timeSinceLast / 1000}s, Interval: ${intervalMs / 1000}s"
                    }
                    if (timeSinceLast > intervalMs) {
                        runCappedCatchUpSync(prefs)
                    } else {
                        logD(
                            "ForegroundSyncController",
                        ) { "Sync skipped: interval not met" }
                    }
                }
            }
        }

        /**
         * Runs the app-open catch-up sync, capped at [MAX_INLINE_RECOMPUTE_DAYS] (HC-007): a
         * foreground, UI-blocking sync must never silently widen to an unbounded window just
         * because the app was closed for a long time -- that recreates the "Pull-to-refresh = FULL
         * catch-up" problem the two-flow contract forbids through the front door. When the real
         * gap exceeds the cap, the capped inline sync still runs (so the user sees *something*
         * immediately) and the durable resync worker is enqueued for the remainder.
         */
        private suspend fun runCappedCatchUpSync(prefs: UserPreferences) {
            val isFirst = prefs.lastSyncTimestamp == 0L
            if (isFirst) {
                workerScheduler.get().scheduleFirstSync()
                return
            }
            val startTimestamp = prefs.lastSyncTimestamp
            val zoneId = prefs.scoringZone()
            val uncappedWindowDays = computeWindowDays(startTimestamp, zoneId)
            val windowDays = uncappedWindowDays.coerceAtMost(MAX_INLINE_RECOMPUTE_DAYS)
            executeSync(windowDays = windowDays)
            if (uncappedWindowDays > MAX_INLINE_RECOMPUTE_DAYS) {
                logI(
                    "ForegroundSyncController",
                    DiagnosticFields(status = SyncStatus.HISTORICAL_RESYNC_REQUIRED),
                ) {
                    "Catch-up window ($uncappedWindowDays days) exceeds the inline cap " +
                        "($MAX_INLINE_RECOMPUTE_DAYS); ran the capped window and enqueued the resync worker"
                }
                workerScheduler.get().scheduleResyncWorker(
                    trigger = RecalcTrigger.CATCH_UP_CAP,
                    triggerDetail = "Catch-up window $uncappedWindowDays days",
                )
            }
        }

        /**
         * First-launch load of the whole retained history. It runs in the durable resync worker, not
         * in the caller's scope: Health Connect refuses reads once the screen turns off, unless a
         * foreground service keeps the app in the foreground.
         *
         * Suspends until the history is loaded and throws if the attempt fails; WorkManager retries
         * it either way. Cancelling the caller does not stop the worker.
         */
        override suspend fun triggerImmediateSync() {
            logD("ForegroundSyncController") { "triggerImmediateSync called" }
            if (settingsRepo.userPreferences.first().lastSyncTimestamp > 0L) {
                logD("ForegroundSyncController") { "First sync skipped: history is already loaded" }
                return
            }
            val historyLoaded =
                merge(
                    settingsRepo.userPreferences.filter { it.lastSyncTimestamp > 0L }.map { true },
                    // Scheduled only once failures are observed, so a fast one is not missed.
                    backgroundRunFailed.onSubscription { workerScheduler.get().scheduleFirstSync() }.map { false },
                ).first()
            check(historyLoaded) { "First sync did not finish; it will be retried" }
        }

        /**
         * Pull-to-refresh entry point: recalculates the current day only (fast, foreground). Full
         * historical recalculation lives behind the Settings "Resync Health Connect data" button,
         * which runs durably in WorkManager.
         */
        override suspend fun triggerDailySync() {
            logD(
                "ForegroundSyncController",
            ) { "triggerDailySync called (current day only)" }
            executeSync(windowDays = 1)
        }

        // --- Background (WorkManager) recalculation publishing -------------------------------------
        // The historical resync runs in HealthResyncWorker. It publishes into the same StateFlows so
        // the existing dashboard progress banner and completion snackbar surface it with no UI rewrite.

        fun onBackgroundRecalcStarted() {
            _isSyncing.value = true
            _recalcProgress.value = null
        }

        fun onBackgroundRecalcProgress(
            phase: ResyncPhase,
            current: Int,
            total: Int,
        ) {
            _recalcProgress.value = RecalcProgress(phase = phase, current = current, total = total)
        }

        fun onBackgroundRecalcFinished(success: Boolean) {
            _isSyncing.value = false
            _recalcProgress.value = null
            if (success) _syncCompletedEvent.tryEmit(Unit) else backgroundRunFailed.tryEmit(Unit)
        }

        private fun computeWindowDays(
            lastSyncTimestamp: Long,
            zoneId: ZoneId,
        ): Int {
            val lastSyncDate = Instant.ofEpochMilli(lastSyncTimestamp).atZone(zoneId).toLocalDate()
            val today = LocalDate.now(clock.withZone(zoneId))
            val daysSince = ChronoUnit.DAYS.between(lastSyncDate, today).toInt()
            return (daysSince + 1).coerceAtLeast(1)
        }

        private suspend fun escalateToHistoricalResync(reason: String) {
            logI(
                "ForegroundSyncController",
                DiagnosticFields(status = SyncStatus.HISTORICAL_RESYNC_REQUIRED),
            ) {
                "Sync requires historical resync, enqueuing worker: $reason"
            }
            workerScheduler.get().scheduleResyncWorker(
                trigger = RecalcTrigger.FOREGROUND_SYNC_ESCALATION,
                triggerDetail = reason,
            )
        }

        private suspend fun executeSync(windowDays: Int) {
            if (!syncMutex.tryLock()) {
                logI("ForegroundSyncController", DiagnosticFields(status = SyncStatus.SKIPPED)) {
                    "Sync already in progress, skipping redundant request"
                }
                return
            }
            val onProgress: (ResyncPhase, Int, Int) -> Unit = { phase, current, total ->
                _recalcProgress.value = RecalcProgress(phase = phase, current = current, total = total)
            }
            try {
                _isSyncing.value = true
                val result = syncUseCase.sync(windowDays = windowDays, onProgress = onProgress)

                if (result is Result.Failure &&
                    result.code == "REQUIRES_HISTORICAL_RESYNC"
                ) {
                    escalateToHistoricalResync(result.reason)
                } else if (result is Result.Failure && result.code in DEFERRED_CODES) {
                    // B: a dense daily window that timed out even after its extended-budget retry,
                    // or a read refused because the app left the foreground, is deferred, not
                    // escalated. No historical-worker handoff (the two-flow contract), no completion
                    // snackbar, no crash -- the next foreground/periodic sync retries the same
                    // idempotent range.
                    logI("ForegroundSyncController", DiagnosticFields(status = SyncStatus.DEFERRED)) {
                        "Daily sync deferred: ${result.reason}; will retry on next sync"
                    }
                } else {
                    result.getOrThrow()
                    logI("ForegroundSyncController", DiagnosticFields(status = SyncStatus.COMPLETED)) { "Sync success" }
                    _syncCompletedEvent.emit(Unit)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logE("ForegroundSyncController", e, DiagnosticFields(status = SyncStatus.FAILED)) { "Sync failed" }
                throw e
            } finally {
                _isSyncing.value = false
                _recalcProgress.value = null
                syncMutex.unlock()
            }
        }

        private companion object {
            val DEFERRED_CODES = setOf("DEFERRED_DAILY_SYNC", HealthConnectReadBlockedException.RESULT_CODE)
        }
    }

private suspend fun WorkerScheduler.scheduleFirstSync() = scheduleResyncWorker(trigger = RecalcTrigger.FIRST_SYNC)
