package app.readylytics.health.core.healthconnect.domain.sync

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
         * ticket per page atomically with that page's own delete, so [drainJournaledRepairTickets]
         * (the same pending-ticket drain [runNormalRecompute] already uses) picks it up regardless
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
                if (!drainJournaledRepairTickets(onProgress)) return HistoricalRecomputeOutcome.RETRY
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
         * Drains [DirtyRangeStore.pending] exactly like [runNormalRecompute]'s own drain loop,
         * stopping (returning `true`) the moment nothing is pending -- unlike that loop, this never
         * falls back to a full-retained-window recompute on an empty first read, since an untouched
         * repair (no device ever excluded, nothing ever journaled) must stay a zero-cost no-op.
         * Returns `false` on a failed recompute so the caller retries.
         *
         * Deliberately does NOT call [discardExpiredDirtyRanges] first, unlike [runNormalRecompute].
         * [DirtyRangeStore.pending] reads globally across every journaling source, not just this
         * repair's own tickets, so a pre-existing expired ticket written by some other path could
         * still be picked up here. The consequence is bounded and harmless, though: an expired
         * ticket only ever widens the drained [ScoreInvalidation.AffectedRange] to also cover a
         * no-longer-retained span, producing one wider-than-necessary (wasteful, not wrong)
         * recompute -- never corruption or a skipped date. Leaving the expiry sweep out of this
         * one-time, best-effort repair path keeps it simple; a dedicated discard pass here would
         * only trim that waste, which is tracked as follow-up debt rather than fixed in this wave.
         */
        private suspend fun drainJournaledRepairTickets(onProgress: RecomputeProgress): Boolean {
            var lastPendingState: List<Pair<Long, LocalDate>>? = null
            while (true) {
                val pending = dirtyRangeStore.pending(DIRTY_RANGE_BATCH_SIZE)
                val currentState = pending.map { it.id to it.nextDay }
                if (pending.isEmpty() || currentState == lastPendingState) return true
                lastPendingState = currentState
                val range =
                    ScoreInvalidation.AffectedRange(pending.minOf { it.nextDay }, pending.maxOf { it.endInclusive })
                val result =
                    fullHistoricalResyncUseCase.execute(
                        recomputeOnly = true,
                        rangeOverride = range,
                        onProgress = onProgress,
                    )
                if (!result.isSuccess) return false
                persistPostRecomputeState(recomputeOnly = true, rangeOverride = range)
            }
        }

        private suspend fun runNormalRecompute(
            request: HistoricalRecomputeRequest.Recompute,
            onProgress: RecomputeProgress,
        ): HistoricalRecomputeOutcome {
            val recomputeOnly = request.recomputeOnly
            val explicitRange = request.explicitRange
            val hasExplicitRange = explicitRange != null
            discardExpiredDirtyRanges()
            recordDiagnostic(request)

            var iterated = false
            var keepDraining = true
            var lastPendingState: List<Pair<Long, LocalDate>>? = null

            while (keepDraining) {
                val pending =
                    if (recomputeOnly && !hasExplicitRange) {
                        dirtyRangeStore.pending(DIRTY_RANGE_BATCH_SIZE)
                    } else {
                        emptyList()
                    }
                val step =
                    resolveNextRange(
                        hasExplicitRange = hasExplicitRange,
                        explicitRange = explicitRange,
                        recomputeOnly = recomputeOnly,
                        iterated = iterated,
                        lastPendingState = lastPendingState,
                        pending = pending,
                    ) ?: break

                lastPendingState = step.nextPendingState
                iterated = true

                val result =
                    fullHistoricalResyncUseCase.execute(
                        recomputeOnly = recomputeOnly,
                        rangeOverride = step.rangeOverride,
                        runId = request.runId,
                        onProgress = onProgress,
                    )

                if (!result.isSuccess) return HistoricalRecomputeOutcome.RETRY

                persistPostRecomputeState(recomputeOnly = recomputeOnly, rangeOverride = step.rangeOverride)
                keepDraining = recomputeOnly && !hasExplicitRange && step.rangeOverride != null
            }
            return HistoricalRecomputeOutcome.COMPLETED
        }

        /**
         * Recorded before running so a run that is killed mid-way is still attributed. A
         * recompute-only drain without an explicit range only walks the pending tickets' span
         * (see [resolveNextRange]), so report that span rather than the full retained window.
         */
        private suspend fun recordDiagnostic(request: HistoricalRecomputeRequest.Recompute) {
            diagnosticRecorder.recordIfLarge(
                trigger = request.trigger,
                triggerDetail = request.triggerDetail,
                recomputeOnly = request.recomputeOnly,
            ) {
                val drainRange =
                    if (request.recomputeOnly && request.explicitRange == null) {
                        pendingTicketRange(dirtyRangeStore.pending(DIRTY_RANGE_BATCH_SIZE))
                    } else {
                        null
                    }
                fullHistoricalResyncUseCase.resolveExecutionRange(
                    request.recomputeOnly,
                    request.explicitRange ?: drainRange,
                )
            }
        }

        private suspend fun discardExpiredDirtyRanges() {
            val prefs = settingsRepository.userPreferences.first()
            val today = LocalDate.now(clock.withZone(prefs.scoringZone()))
            val retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today)
            dirtyRangeStore.discardBefore(retentionStart)
            dirtyRangeStore.discardRetiredAgingTickets()
        }

        private suspend fun persistPostRecomputeState(
            recomputeOnly: Boolean,
            rangeOverride: ScoreInvalidation.AffectedRange?,
        ) {
            try {
                val prefs = settingsRepository.userPreferences.first()
                val today = LocalDate.now(clock.withZone(prefs.scoringZone()))
                if (coversRetainedHistory(recomputeOnly, rangeOverride, prefs, today) &&
                    prefs.scoringVersion < SettingsDefaults.CURRENT_SCORING_VERSION
                ) {
                    settingsRepository.updateScoringVersion(SettingsDefaults.CURRENT_SCORING_VERSION)
                }
                settingsRepository.updateSleepScoreRecalcBaseline(
                    weightProfile = prefs.sleepScoreWeightProfile,
                    goalSleepHours = prefs.goalSleepHours,
                    hypersomniaOnsetPercent = prefs.hypersomniaOnsetPercent,
                )
                if (prefs.lastAppliedTrainingReadinessResidualFatigueScale == null ||
                    prefs.lastAppliedTrainingReadinessLoadBalanceWeight == null
                ) {
                    settingsRepository.updateTrainingReadinessConfig(prefs.appliedTrainingReadinessConfig())
                }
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

private data class NextRecomputeStep(
    val rangeOverride: ScoreInvalidation.AffectedRange?,
    val nextPendingState: List<Pair<Long, LocalDate>>?,
)

private fun resolveNextRange(
    hasExplicitRange: Boolean,
    explicitRange: ScoreInvalidation.AffectedRange?,
    recomputeOnly: Boolean,
    iterated: Boolean,
    lastPendingState: List<Pair<Long, LocalDate>>?,
    pending: List<DirtyTicket>,
): NextRecomputeStep? =
    when {
        hasExplicitRange -> NextRecomputeStep(explicitRange, null)
        !recomputeOnly -> NextRecomputeStep(null, null)
        else -> {
            val currentState = pending.map { it.id to it.nextDay }
            when {
                pending.isEmpty() || currentState == lastPendingState ->
                    if (iterated) null else NextRecomputeStep(null, currentState)
                else -> NextRecomputeStep(pendingTicketRange(pending), currentState)
            }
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
