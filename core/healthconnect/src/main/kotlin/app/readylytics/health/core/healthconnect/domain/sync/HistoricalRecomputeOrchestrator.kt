package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.crashreport.RecalcDiagnosticRecorder
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.preferences.SettingsDefaults
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.appliedTrainingReadinessConfig
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.sync.DirtyRangeStore
import app.readylytics.health.core.model.domain.sync.DirtyTicket
import app.readylytics.health.core.model.domain.sync.FAILED_DAY_DIRTY_REASON
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation
import app.readylytics.health.core.model.domain.sync.SelectedSourcePruner
import app.readylytics.health.core.model.domain.util.RetentionBounds
import app.readylytics.health.core.model.domain.util.logE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

typealias RecomputeProgress = (phase: ResyncPhase, current: Int, total: Int) -> Unit

enum class HistoricalRecomputeOutcome {
    COMPLETED,

    /** Nothing was lost; running the same request again resumes idempotently. */
    RETRY,
}

/**
 * Decides what a background recompute covers and what is persisted once it succeeds. The caller
 * (`HealthResyncWorker` in `app`) owns everything WorkManager-specific: input parsing, the
 * foreground service, notifications, and mapping the outcome and exceptions to a worker result.
 *
 * Exceptions, including [CancellationException], propagate to the caller. No scoring math lives
 * here; every recompute goes through [FullHistoricalResyncUseCase].
 */
@Singleton
class HistoricalRecomputeOrchestrator
    @Inject
    constructor(
        private val fullHistoricalResyncUseCase: FullHistoricalResyncUseCase,
        private val settingsRepository: SettingsRepository,
        private val dirtyRangeStore: DirtyRangeStore,
        private val selectedSourcePruner: SelectedSourcePruner,
        private val healthMutationCoordinator: HealthMutationCoordinator,
        private val diagnosticRecorder: RecalcDiagnosticRecorder,
        private val clock: Clock,
    ) {
        suspend fun run(
            request: HistoricalRecomputeRequest,
            onProgress: RecomputeProgress,
        ): HistoricalRecomputeOutcome =
            when (request) {
                is HistoricalRecomputeRequest.TrainingReadinessProjection ->
                    runTrainingReadinessProjection(request.config, onProgress)
                HistoricalRecomputeRequest.SelectedWorkoutRepair -> runSelectedWorkoutRepair(onProgress)
                is HistoricalRecomputeRequest.Recompute -> runNormalRecompute(request, onProgress)
            }

        private suspend fun runTrainingReadinessProjection(
            config: TrainingReadinessConfig,
            onProgress: RecomputeProgress,
        ): HistoricalRecomputeOutcome {
            val result =
                fullHistoricalResyncUseCase.executeTrainingReadinessProjection(config) { current, total ->
                    onProgress(ResyncPhase.RECOMPUTE, current, total)
                }
            if (!result.isSuccess) return HistoricalRecomputeOutcome.RETRY
            settingsRepository.updateTrainingReadinessConfig(config)
            return HistoricalRecomputeOutcome.COMPLETED
        }

        /**
         * WP-17 (HC-102): one-time startup repair for workouts stranded by a now-deselected
         * device that were already imported before this app version added de-selection pruning
         * ([SelectedSourcePruner.prune] only ever runs forward from a new sync window). Does zero
         * Health Connect reads: [SelectedSourcePruner.pruneExcludedWorkouts] is a Room-only delete,
         * and the recompute below reuses the existing `recomputeOnly = true` path. A user who never
         * changed their device selection (or has none excluded to delete) still reaches
         * [SettingsRepository.updateSelectedWorkoutRepairCompleted] so the gate stops re-enqueuing.
         *
         * Fix-round-3 (durability): the range to recompute is no longer derived from this attempt's
         * live prune result -- `SelectedSourcePrunerImpl` now journals a durable `dirty_ranges`
         * ticket per page atomically with that page's own delete, so [drainPendingTickets] picks it up regardless
         * of whether THIS attempt's prune found anything left to delete. A worker killed after a
         * page's delete committed but before recompute succeeds therefore retries correctly: the
         * ticket survives even though a retry's prune reports nothing more to prune.
         */
        private suspend fun runSelectedWorkoutRepair(onProgress: RecomputeProgress): HistoricalRecomputeOutcome {
            val prefs = settingsRepository.userPreferences.first()

            if (!prefs.selectedWorkoutRepairCompleted) {
                val zoneId = prefs.scoringZone()
                val today = LocalDate.now(clock.withZone(zoneId))
                val retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today)
                pruneExcludedWorkoutsIfSelected(prefs, retentionStart, today, zoneId)
                if (!drainPendingTickets(runId = null, onProgress)) return HistoricalRecomputeOutcome.RETRY
                settingsRepository.updateSelectedWorkoutRepairCompleted(true)
            }

            return HistoricalRecomputeOutcome.COMPLETED
        }

        /**
         * No-op when there is no excluded device. The prune's own durable journaling (see
         * `SelectedSourcePrunerImpl`) is what carries "what needs recompute" forward, so the pruned
         * range is intentionally discarded.
         */
        private suspend fun pruneExcludedWorkoutsIfSelected(
            prefs: UserPreferences,
            retentionStart: LocalDate,
            today: LocalDate,
            zoneId: ZoneId,
        ) {
            val selectedDevice = prefs.deviceByDataType[HealthDataType.EXERCISE.name]
            if (selectedDevice.isNullOrBlank()) return
            healthMutationCoordinator.withMutation {
                selectedSourcePruner.pruneExcludedWorkouts(retentionStart, today, selectedDevice, zoneId)
            }
        }

        /**
         * Recomputes the span of the pending tickets until none are left or a pass makes no progress.
         * Does nothing when nothing is pending. Returns `false` on a failed recompute so the caller
         * retries.
         *
         * The selected-workout repair calls this without [discardExpiredDirtyRanges] first. An expired
         * ticket can then only widen the span, which costs time but skips and corrupts nothing.
         */
        private suspend fun drainPendingTickets(
            runId: String?,
            onProgress: RecomputeProgress,
        ): Boolean {
            // The daily sync stops retrying a failed day after a week but keeps scoring new days without it.
            dirtyRangeStore.extendTickets(FAILED_DAY_DIRTY_REASON, settingsRepository.scoringToday(clock))
            var lastPendingState: List<Pair<Long, LocalDate>>? = null
            while (true) {
                val pending = dirtyRangeStore.pending(DIRTY_RANGE_BATCH_SIZE)
                val currentState = pending.map { it.id to it.nextDay }
                val range = pendingTicketRange(pending)
                if (range == null || currentState == lastPendingState) return true
                lastPendingState = currentState
                val request = HistoricalRecomputeRequest.Recompute(recomputeOnly = true, runId = runId)
                if (!recomputeOnce(request, range, onProgress)) return false
            }
        }

        private suspend fun runNormalRecompute(
            request: HistoricalRecomputeRequest.Recompute,
            onProgress: RecomputeProgress,
        ): HistoricalRecomputeOutcome {
            discardExpiredDirtyRanges()
            recordDiagnostic(request)

            val scope = request.scope
            val completed =
                when {
                    request.recomputeOnly && scope is RecomputeScope.PendingTickets ->
                        drainPendingTickets(request.runId, onProgress)
                    request.recomputeOnly && scope is RecomputeScope.Range ->
                        recomputeOnce(request, scope.range, onProgress)
                    else -> recomputeOnce(request, null, onProgress)
                }
            return if (completed) HistoricalRecomputeOutcome.COMPLETED else HistoricalRecomputeOutcome.RETRY
        }

        private suspend fun recomputeOnce(
            request: HistoricalRecomputeRequest.Recompute,
            range: ScoreInvalidation.AffectedRange?,
            onProgress: RecomputeProgress,
        ): Boolean {
            // Read before the run: a setting changed while it runs is not applied to every day.
            val prefsAtStart = settingsRepository.userPreferences.first()
            val result =
                fullHistoricalResyncUseCase.execute(
                    recomputeOnly = request.recomputeOnly,
                    rangeOverride = range,
                    runId = request.runId,
                    onProgress = onProgress,
                )
            if (!result.isSuccess) return false
            persistPostRecomputeState(request.recomputeOnly, range, prefsAtStart)
            return true
        }

        /**
         * Recorded before running so a run that is killed mid-way is still attributed. A drain only
         * walks the pending tickets' span, so report that span rather than the retained window.
         */
        private suspend fun recordDiagnostic(request: HistoricalRecomputeRequest.Recompute) {
            diagnosticRecorder.recordIfLarge(
                trigger = request.trigger,
                triggerDetail = request.triggerDetail,
                recomputeOnly = request.recomputeOnly,
            ) {
                when (val scope = request.scope) {
                    RecomputeScope.FullHistory ->
                        fullHistoricalResyncUseCase.resolveExecutionRange(request.recomputeOnly, null)
                    is RecomputeScope.Range ->
                        fullHistoricalResyncUseCase.resolveExecutionRange(request.recomputeOnly, scope.range)
                    RecomputeScope.PendingTickets ->
                        pendingTicketRange(dirtyRangeStore.pending(DIRTY_RANGE_BATCH_SIZE))?.let {
                            fullHistoricalResyncUseCase.resolveExecutionRange(request.recomputeOnly, it)
                        }
                }
            }
        }

        private suspend fun discardExpiredDirtyRanges() {
            val prefs = settingsRepository.userPreferences.first()
            val today = LocalDate.now(clock.withZone(prefs.scoringZone()))
            val retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today)
            dirtyRangeStore.discardBefore(retentionStart)
            dirtyRangeStore.discardRetiredAgingTickets()
        }

        /**
         * Scoring version and sleep inputs are recorded as applied only when the run covered all
         * retained history; otherwise older days still hold scores made with the previous values.
         */
        private suspend fun persistPostRecomputeState(
            recomputeOnly: Boolean,
            rangeOverride: ScoreInvalidation.AffectedRange?,
            prefsAtStart: UserPreferences,
        ) {
            try {
                val today = LocalDate.now(clock.withZone(prefsAtStart.scoringZone()))
                if (coversRetainedHistory(recomputeOnly, rangeOverride, prefsAtStart, today)) {
                    if (prefsAtStart.scoringVersion < SettingsDefaults.CURRENT_SCORING_VERSION) {
                        settingsRepository.updateScoringVersion(SettingsDefaults.CURRENT_SCORING_VERSION)
                    }
                    settingsRepository.updateSleepScoreRecalcBaseline(
                        weightProfile = prefsAtStart.sleepScoreWeightProfile,
                        goalSleepHours = prefsAtStart.goalSleepHours,
                        hypersomniaOnsetPercent = prefsAtStart.hypersomniaOnsetPercent,
                    )
                }
                settingsRepository.initialiseAppliedTrainingReadinessConfig()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logE(TAG, e) { "Failed to persist post-recompute scoring version/baseline" }
            }
        }

        private companion object {
            const val DIRTY_RANGE_BATCH_SIZE = 100
            const val TAG = "HistoricalRecomputeOrchestrator"
        }
    }

private suspend fun SettingsRepository.scoringToday(clock: Clock): LocalDate =
    LocalDate.now(clock.withZone(userPreferences.first().scoringZone()))

/** Stores the defaults scoring already falls back to, so a missing value needs no coverage check. */
private suspend fun SettingsRepository.initialiseAppliedTrainingReadinessConfig() {
    val prefs = userPreferences.first()
    if (prefs.lastAppliedTrainingReadinessResidualFatigueScale == null ||
        prefs.lastAppliedTrainingReadinessLoadBalanceWeight == null
    ) {
        updateTrainingReadinessConfig(prefs.appliedTrainingReadinessConfig())
    }
}

/** The span a recompute-only drain walks for [pending]: earliest cursor through latest end, or null. */
internal fun pendingTicketRange(pending: List<DirtyTicket>): ScoreInvalidation.AffectedRange? =
    if (pending.isEmpty()) {
        null
    } else {
        ScoreInvalidation.AffectedRange(pending.minOf { it.nextDay }, pending.maxOf { it.endInclusive })
    }

internal fun coversRetainedHistory(
    recomputeOnly: Boolean,
    rangeOverride: ScoreInvalidation.AffectedRange?,
    prefs: UserPreferences,
    today: LocalDate,
): Boolean {
    if (!recomputeOnly || rangeOverride == null) return true
    val retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today)
    return !rangeOverride.start.isAfter(retentionStart) && !rangeOverride.endInclusive.isBefore(today)
}
