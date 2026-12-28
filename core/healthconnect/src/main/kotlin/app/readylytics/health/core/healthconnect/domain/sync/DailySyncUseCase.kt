package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.scoring.domain.scoring.components.Phase

import app.readylytics.health.core.scoring.domain.recompute.DailyRecomputeSupport
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionRevokedException
import app.readylytics.health.core.model.domain.repository.HealthConnectWindowTimeoutException
import app.readylytics.health.core.model.domain.repository.WalDiagnostics
import app.readylytics.health.core.model.domain.repository.WalkForwardContexts
import app.readylytics.health.core.scoring.domain.scoring.RasSourceModeBootstrapUseCase
import app.readylytics.health.core.model.domain.sync.*
import app.readylytics.health.core.model.domain.sync.StepAttribution
import app.readylytics.health.core.model.domain.sync.link.SessionLinkReconciler
import app.readylytics.health.core.model.domain.util.RetentionBounds
import app.readylytics.health.core.model.domain.util.logD
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.model.domain.util.logI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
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
        private val dirtyRangeStore: DirtyRangeStore,
    ) {
        private val sessionLinkReconciler get() = ingestion.sessionLinkReconciler
        private val changeSynchronizer get() = ingestion.changeSynchronizer
        private val healthIngestionStore get() = ingestion.healthIngestionStore
        private val ingestionCoordinator get() = ingestion.ingestionCoordinator
        private val stepCountFetcher get() = ingestion.stepCountFetcher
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
                logE("DailySyncUseCase", e) {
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

        /**
         * Final-review fix (Finding 1): journals a durable dirty-range ticket covering
         * [affectedDates]' dependency closure, for [run]'s mid-loop continuation commit. Budget
         * exhaustion there commits the change-synchronizer's candidate tokens past a page before
         * this run's own walk-forward recompute has reached that page's dates -- an EXERCISE
         * upsert with `keep=true` never runs `deleteRecordsAndJournal`
         * (`HealthChangeSynchronizerImpl.persistPreparedWorkouts`), and a brand-new record of any
         * type has no prior row for the delete-side journal to resolve an affected date from
         * (`DeletionJournalContext` requires `affected.isNotEmpty()`), so without this call nothing
         * durable records that those dates still need recompute if the process dies before the
         * walk-forward further down runs. Same increment-then-append pattern as
         * `SelectedSourcePrunerImpl.journalPrunedPage`, routed through [DirtyRangeStore.journalDirtyRange]
         * (rather than the Room DAOs that method injects directly) since this class lives across
         * the `core:healthconnect`/`core:database` module boundary and only holds this interface.
         * No-op when [affectedDates] is empty.
         */
        private suspend fun journalContinuationTicket(
            affectedDates: Set<java.time.LocalDate>,
            retentionStart: java.time.LocalDate,
            today: java.time.LocalDate,
        ) {
            if (affectedDates.isEmpty()) return
            val changed = ScoreInvalidation.AffectedRange(affectedDates.min(), affectedDates.max())
            ScoreInvalidation
                .dependencyClosure(changed, ScoreInvalidation.Reason.UNKNOWN, retentionStart, today)
                ?.let { closure ->
                    dirtyRangeStore.journalDirtyRange(closure.start, closure.endInclusive, "UNKNOWN", "ACTIVE")
                }
        }

        /**
         * Task 5: the earliest day the inline (non-escalated) walk-forward must recompute, widened
         * so it also satisfies [ScoreInvalidation.exampleFanOutRange]'s dependency -- a corrected or
         * deleted workout on [outOfWindowAffected] can change which past workouts are eligible as
         * recommendation examples for [ScoreInvalidation.EXAMPLE_SELECTION_LOOKBACK_DAYS] days after
         * it. The naive floor (earliest out-of-window affected day, absorbed contiguously through
         * [today] by this method's caller) already happens to satisfy that dependency today, since
         * this walk-forward always recomputes through `today` and the fan-out's own end is capped at
         * `today` too -- but that coverage was previously an *unwritten* invariant of this date
         * arithmetic, silently broken by any future change that narrows it. Routing the floor through
         * the shared, tested [ScoreInvalidation] utility instead makes the dependency explicit and
         * `merge`s in the wider of the two (never narrower, per [ScoreInvalidation.merge]) so a
         * regression here fails the exact-range assertions in `DailySyncUseCaseTest` instead of
         * silently letting recommendation examples go stale.
         */
        private fun resolveInlineOldestTargetDay(
            outOfWindowAffected: List<java.time.LocalDate>,
            standardOldest: java.time.LocalDate,
            today: java.time.LocalDate,
            prefs: UserPreferences,
        ): java.time.LocalDate {
            val naiveOldest = outOfWindowAffected.minOrNull() ?: return standardOldest
            val retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today)
            val exampleFanOut =
                ScoreInvalidation.merge(
                    outOfWindowAffected.map { ScoreInvalidation.exampleFanOutRange(it, today, retentionStart) },
                )
            return ScoreInvalidation
                .merge(ScoreInvalidation.AffectedRange(naiveOldest, today), exampleFanOut)
                ?.start
                ?: naiveOldest
        }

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
                try {
                    logI("DailySyncUseCase") { "Starting sync (window=$windowDays days)..." }
                    // Migrate any legacy global "primary device" into the per-data-type map.
                    settingsRepo.migrateDeviceSelectionIfNeeded()
                    // One-time bootstrap of rasSourceMode for existing users (no-op after first run).
                    rasSourceModeBootstrapUseCase()
                    val initialPrefs = settingsRepo.userPreferences.first()

                    recomputeSupport.refreshAutoMaxHr(initialPrefs)
                    // Re-fetch preferences in case they were updated by refreshAutoMaxHr
                    val prefs = settingsRepo.userPreferences.first()

                    // Resolve day boundaries via the stored scoring timezone (falls back to the
                    // device zone when un-seeded) so the recompute window stays aligned with the
                    // scoring engine even if the device timezone changes.
                    val runContext = ScoringRunContext.capture(prefs, clock.instant())
                    val zoneId = runContext.zoneId
                    val today = runContext.today

                    var continuationRequired = true
                    val affectedDates = mutableSetOf<java.time.LocalDate>()
                    val nextIntervalTokens = mutableMapOf<String, String>()
                    val nextTokens = mutableMapOf<
                        app.readylytics.health.core.model.domain.model.HealthDataType, String>()

                    while (continuationRequired) {
                        ensureActive()
                        val outcome = changeSynchronizer.applyPendingChanges()
                        affectedDates.addAll(outcome.affectedDates)

                        // continuationRequired=true always pairs with requiresFullResync=true on
                        // budget exhaustion (brief Step 3), so requiresFullResync alone must never
                        // be latched into a persistent flag here -- only a genuine OTHER full-resync
                        // reason (continuationRequired=false) is terminal. Returning immediately
                        // inline (rather than setting a var read after the loop) means a later
                        // iteration that successfully drains the backlog is never overridden by an
                        // earlier budget-exhaustion iteration's transient requiresFullResync=true.
                        if (outcome.requiresFullResync && !outcome.continuationRequired) {
                            // No page of this call's token advanced far enough to be safely
                            // tokenized, so nothing accumulated so far is committed. The caller
                            // retries after a historical resync, which re-derives everything from
                            // scratch.
                            return@withContext Result.failure(
                                "Requires historical resync: ${outcome.fullResyncReason}",
                                "REQUIRES_HISTORICAL_RESYNC",
                            )
                        }

                        if (outcome.nextTokens.isNotEmpty()) {
                            nextTokens.putAll(outcome.nextTokens)
                        }

                        nextIntervalTokens.putAll(outcome.nextIntervalTokens)
                        continuationRequired = outcome.continuationRequired
                        if (continuationRequired) {
                            // Budget exhaustion: every page applied so far already committed its
                            // own Room transaction, but NOT every write path also journals a
                            // durable dirty-range ticket for its dates -- an EXERCISE upsert with
                            // keep=true never runs deleteRecordsAndJournal
                            // (HealthChangeSynchronizerImpl.persistPreparedWorkouts), and a
                            // brand-new record of any type has no prior row for the delete-side
                            // journal to resolve an affected date from (DeletionJournalContext
                            // requires affected.isNotEmpty()). So this page's own affected dates
                            // must be journaled here, before the candidate tokens below let the
                            // next applyPendingChanges() call resume past this page -- otherwise a
                            // crash before the walk-forward recompute further down runs leaves
                            // nothing durable recording that this page's dates still need
                            // recomputing, and a retry resumes from the committed token past them
                            // forever (final-review Finding 1).
                            journalContinuationTicket(
                                affectedDates = outcome.affectedDates,
                                retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today),
                                today = today,
                            )
                            // Persisting the candidate tokens now is what lets the next
                            // applyPendingChanges() call resume past this point instead of
                            // re-fetching -- and re-applying -- the same already-committed pages
                            // forever.
                            changeSynchronizer.commitTokens(outcome.nextTokens, outcome.nextIntervalTokens)
                        }
                    }

                    val standardDays = (0 until windowDays).map { today.minusDays(it.toLong()) }.toSet()
                    val standardOldest = standardDays.minOrNull() ?: today

                    val inlineFloor = today.minusDays(MAX_INLINE_RECOMPUTE_DAYS.toLong())
                    val outOfWindowAffected = affectedDates.filter { it.isBefore(standardOldest) }
                    var requiresHistoricalResync = false
                    if (outOfWindowAffected.any { it.isBefore(inlineFloor) }) {
                        requiresHistoricalResync = true
                    }
                    val oldestTargetDay =
                        if (requiresHistoricalResync) {
                            standardOldest
                        } else {
                            resolveInlineOldestTargetDay(outOfWindowAffected, standardOldest, today, prefs)
                        }

                    val windowEnd = today.plusDays(1).atStartOfDay(zoneId).toInstant()
                    val todayMidnight = today.atStartOfDay(zoneId).toInstant()

                    // Overnight sleep sessions cross midnight: a session ending inside the
                    // recompute range may begin the previous evening. Reach the raw-sample fetch
                    // back one extra day from the earliest target day so pre-midnight HR/HRV
                    // samples of the earliest in-range night are captured.
                    val ingestStart = oldestTargetDay.minusDays(1).atStartOfDay(zoneId).toInstant()

                    val ingestStartedAt = clock.millis()
                    // B′: split the recent-window ingest into today's segment and the overnight
                    // back-day reach-back so each gets its own read budget and the user-facing day
                    // completes (and scores) before the denser back-day. Both segments stay inside
                    // the original [ingestStart, windowEnd) range, so the current-day-only contract
                    // is unchanged; the full-range reconcile below re-derives session links across
                    // the segment boundary (chunk-independent determinism).
                    try {
                        ingestSegment(
                            todayMidnight,
                            windowEnd,
                            prefs,
                            windowBudgetMs = DEFAULT_DAILY_INGEST_BUDGET_MS,
                            onProgress = onProgress,
                        )
                    } catch (e: HealthConnectWindowTimeoutException) {
                        logE("DailySyncUseCase", e) { "Today's ingest deferred: window too dense" }
                        return@withContext Result.failure(
                            "Today's Health Connect data too dense for foreground sync",
                            "DEFERRED_DAILY_SYNC",
                        )
                    }
                    // Fix for Task 4 review Finding 1: today's segment succeeded, so this run's own
                    // DAILY_SYNC chunk ids are now known -- purge every other DAILY_SYNC chunk (i.e.
                    // every earlier day's staging) before the back-day segment stages a new one, so
                    // staging never accumulates across days.
                    ingestionCoordinator.clearStaleDailyStaging(
                        keepChunkIds =
                            setOf(
                                ScanIdentities.daily(todayMidnight).chunkId,
                                ScanIdentities.daily(ingestStart).chunkId,
                            ),
                    )
                    try {
                        ingestSegment(
                            ingestStart,
                            todayMidnight,
                            prefs,
                            windowBudgetMs = BACK_DAY_INGEST_BUDGET_MS,
                            onProgress = onProgress,
                        )
                    } catch (e: HealthConnectWindowTimeoutException) {
                        logE("DailySyncUseCase", e) {
                            "Back-day ingest deferred; continuing with today's data"
                        }
                    }
                    logD("HealthSync.Phase") {
                        "INGEST completed in ${clock.millis() - ingestStartedAt}ms"
                    }

                    onProgress?.invoke(ResyncPhase.RECONCILE, 0, 0)
                    val reconcileStartedAt = clock.millis()
                    sessionLinkReconciler.reconcile(
                        startMs = ingestStart.toEpochMilli(),
                        endMs = windowEnd.toEpochMilli() - 1,
                        zoneThresholds =
                            app.readylytics.health.core.model.domain.heartrate.ZoneThresholds.create(
                                prefs.zone1MinBpm,
                                prefs.zone1MaxBpm,
                                prefs.zone2MaxBpm,
                                prefs.zone3MaxBpm,
                                prefs.zone4MaxBpm,
                            ),
                    )
                    logD("HealthSync.Phase") {
                        "RECONCILE completed in ${clock.millis() - reconcileStartedAt}ms"
                    }

                    // Drain dirty tickets this run can cheaply reach (typically the overnight
                    // back-day the ingest above reaches into): the walk-forward must publish a
                    // ticket's cursor day for it to advance, or it lingers and re-enqueues a
                    // background recompute on every later process start.
                    val recomputeStartDay = recomputeSupport.resolveRecomputeStartDay(oldestTargetDay, inlineFloor)
                    val stepsDevice =
                        prefs.deviceByDataType[HealthDataType.STEPS.name]?.takeIf { it.isNotBlank() }
                    val totalDays = ChronoUnit.DAYS.between(recomputeStartDay, today).toInt() + 1
                    if (totalDays > LARGE_INLINE_WINDOW_DAYS) {
                        logI("DailySyncUseCase") {
                            "Inline recompute widened to $totalDays days ($recomputeStartDay..$today): " +
                                "window=$windowDays, outOfWindowAffected=${outOfWindowAffected.sorted()}"
                        }
                    }
                    val stepsMap = stepCountFetcher.fetchWindow(today, totalDays, zoneId, stepsDevice)

                    // PERF-002/WP-20/WP-22 on the daily path: fetch the workout-only/everyday-HR
                    // TRIMP series and the RHR/HRV baseline sleep-session window ONCE for the whole
                    // walk-forward, instead of every recomputed day independently re-querying its
                    // own 84-/56-day lookback. Same batched-once shape as stepsMap above, and the
                    // same contexts ResyncRangeUseCase already builds. Built over the *widened*
                    // [recomputeStartDay, today] range so a day absorbed from outcome.affectedDates
                    // sees a complete series.
                    val trimpContext =
                        recomputeSupport.buildWalkForwardTrimpContext(recomputeStartDay, today, zoneId)
                    val baselineContext =
                        recomputeSupport.buildWalkForwardBaselineContext(recomputeStartDay, today, zoneId)
                    // WP-27: prefetch historical seed impulses once for the whole
                    // walk-forward (exact retained history). Mutable state accumulator, advanced once
                    // per recomputed day in the chronological loop below.
                    val fatigueContext =
                        recomputeSupport.buildWalkForwardFatigueContext(
                            recomputeStartDay,
                            today,
                            prefs,
                            runContext,
                        )
                    // PERF: fetch the wearable-VO2-Max series once for the whole walk-forward,
                    // same batched-once shape as trimpContext/baselineContext/fatigueContext above.
                    val vo2MaxContext =
                        recomputeSupport.buildWalkForwardVo2MaxContext(recomputeStartDay, today, zoneId)
                    val rasContext =
                        recomputeSupport.buildWalkForwardRasContext(recomputeStartDay, zoneId)

                    var processedDays = 0
                    onProgress?.invoke(ResyncPhase.RECOMPUTE, processedDays, totalDays)

                    var successCount = 0
                    var failureCount = 0

                    // R2-CACHE-002: Chunk daily walk-forward recompute per day. Baseline clear executes
                    // in its own transaction first, and each day's recompute is committed in its own
                    // inRecomputeTransaction block so cancellation or interruption commits already-calculated
                    // days cooperatively without rolling back the entire multi-day window.
                    val recomputeStartedAt = clock.millis()
                    // 1. Initial transaction: clear frozen baselines for the full window
                    recomputeSupport.inRecomputeTransaction {
                        healthIngestionStore.clearFrozenBaselines(recomputeStartDay, today.plusDays(1), zoneId)
                    }

                    // 2. Per-day transactions: commit each day's recompute individually
                    var dayToScore = recomputeStartDay
                    while (!dayToScore.isAfter(today)) {
                        ensureActive()
                        val currentDay = dayToScore
                        val steps =
                            StepAttribution.resolve(
                                currentDay,
                                stepsMap,
                                stepsDeviceSelected = stepsDevice != null,
                                recomputeOnly = false,
                            )
                        val result =
                            recomputeSupport.inRecomputeTransaction {
                                recomputeSupport.recomputeDay(
                                    currentDay,
                                    steps,
                                    prefs,
                                    WalkForwardContexts(
                                        trimp = trimpContext,
                                        baseline = baselineContext,
                                        fatigue = fatigueContext,
                                        vo2Max = vo2MaxContext,
                                        ras = rasContext,
                                    ),
                                    runContext,
                                )
                            }


                        when (result) {
                            is Result.Success -> {
                                successCount++
                                logD("DailySyncUseCase") { "Day $currentDay: SUCCESS" }
                            }
                            is Result.Failure -> {
                                failureCount++
                                logI("DailySyncUseCase") { "Day $currentDay: FAILED - ${result.reason}" }
                            }
                        }
                        processedDays++
                        onProgress?.invoke(ResyncPhase.RECOMPUTE, processedDays, totalDays)
                        dayToScore = dayToScore.plusDays(1)
                        yield()
                    }
                    logD("HealthSync.Phase") {
                        "RECOMPUTE completed in ${clock.millis() - recomputeStartedAt}ms"
                    }

                    logI("DailySyncUseCase") {
                        "Sync complete: $successCount succeeded, $failureCount failed"
                    }
                    logD("HealthSync.Wal") { "WAL file size: ${walDiagnostics.walFileSizeInfo()}" }
                    if (failureCount > 0) {
                        return@withContext Result.failure(
                            "One or more daily summaries failed",
                            "SYNC_PARTIAL_FAILURE",
                        )
                    }
                    if (requiresHistoricalResync) {
                        // An out-of-window affected date older than inlineFloor is NOT covered by
                        // this run's walk-forward recompute above, and nothing else durably
                        // tickets it here -- so the candidate tokens must stay uncommitted. The
                        // REQUIRES_HISTORICAL_RESYNC escalation is what covers it instead: the
                        // caller's resync re-derives everything from scratch, tokens included.
                        val staleDates =
                            outOfWindowAffected.filter { it.isBefore(inlineFloor) }.sorted().take(MAX_REPORTED_DATES)
                        Result.failure(
                            "Requires historical resync: Health Connect changes before $inlineFloor on $staleDates",
                            "REQUIRES_HISTORICAL_RESYNC",
                        )
                    } else {
                        // Every affected date was covered by the walk-forward recompute just run,
                        // so the candidate tokens are now safe to commit.
                        changeSynchronizer.commitTokens(nextTokens, nextIntervalTokens)
                        settingsRepo.updateLastSyncTimestamp(clock.millis())
                        Result.success(Unit)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HealthConnectPermissionRevokedException) {
                    // Rethrow (rather than flattening to SYNC_ERROR below) so ForegroundSyncController
                    // can route the user to the permission-recovery flow instead of a generic failure.
                    logE("DailySyncUseCase") { "Sync stopped by Health Connect permission failure: ${e.message}" }
                    throw e
                } catch (e: Exception) {
                    logE("DailySyncUseCase", e) { "Sync failed" }
                    Result.failure("Sync failed", "SYNC_ERROR")
                }
            }
    }
