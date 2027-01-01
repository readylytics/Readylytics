package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.WalkForwardContexts
import app.readylytics.health.core.model.domain.sync.HealthIngestionStore
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScoringRunContext
import app.readylytics.health.core.model.domain.sync.StepAttribution
import app.readylytics.health.core.model.domain.util.DiagnosticFields
import app.readylytics.health.core.model.domain.util.SyncStatus
import app.readylytics.health.core.model.domain.util.SyncStep
import app.readylytics.health.core.model.domain.util.logI
import app.readylytics.health.core.model.domain.util.timedScoringStep
import app.readylytics.health.core.model.domain.util.timedSyncStep
import app.readylytics.health.core.scoring.domain.recompute.DailyRecomputeSupport
import app.readylytics.health.core.scoring.domain.recompute.journalFailedDay
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield

/** Walk-forward recompute of the recent days for [DailySyncUseCase]. */
internal class DailyRecomputePhase(
    private val recomputeSupport: DailyRecomputeSupport,
    private val stepCountFetcher: StepCountFetcher,
    private val healthIngestionStore: HealthIngestionStore,
    private val clock: Clock,
) {
    /**
     * A day that cannot be scored is journaled as pending work and the walk continues.
     *
     * @return the number of days whose summary could not be computed.
     */
    suspend fun run(
        window: DailySyncWindow,
        prefs: UserPreferences,
        runContext: ScoringRunContext,
        onProgress: ((phase: ResyncPhase, current: Int, total: Int) -> Unit)?,
    ): Int {
        val today = window.today
        val zoneId = window.zoneId
        // Drain dirty tickets this run can cheaply reach (typically the overnight
        // back-day the ingest above reaches into): the walk-forward must publish a
        // ticket's cursor day for it to advance, or it lingers and re-enqueues a
        // background recompute on every later process start.
        val startDay = recomputeSupport.resolveRecomputeStartDay(window.oldestTargetDay, window.inlineFloor)
        val stepsDevice = prefs.deviceByDataType[HealthDataType.STEPS.name]?.takeIf { it.isNotBlank() }
        val totalDays = ChronoUnit.DAYS.between(startDay, today).toInt() + 1
        if (totalDays > LARGE_INLINE_WINDOW_DAYS) {
            logI(TAG) {
                "Inline recompute widened to $totalDays days ($startDay..$today): " +
                    "window=${window.windowDays}, outOfWindowAffected=${window.outOfWindowAffected.sorted()}"
            }
        }
        val stepsMap =
            clock.timedSyncStep(TAG, SyncStep.STEP_COUNTS) {
                stepCountFetcher.fetchWindow(today, totalDays, zoneId, stepsDevice)
            }
        val contexts =
            clock.timedSyncStep(TAG, SyncStep.SCORING_CONTEXT) {
                buildWalkForwardContexts(startDay, window, prefs, runContext)
            }

        onProgress?.invoke(ResyncPhase.RECOMPUTE, 0, totalDays)
        return clock.timedSyncStep(TAG, SyncStep.RECOMPUTE) {
            // R2-CACHE-002: Chunk daily walk-forward recompute per day. Baseline clear executes
            // in its own transaction first, and each day's recompute is committed in its own
            // inRecomputeTransaction block so cancellation or interruption commits already-calculated
            // days cooperatively without rolling back the entire multi-day window.
            // 1. Initial transaction: clear frozen baselines for the full window
            recomputeSupport.inRecomputeTransaction {
                healthIngestionStore.clearFrozenBaselines(startDay, today.plusDays(1), zoneId)
            }

            // 2. Per-day transactions: commit each day's recompute individually
            var failureCount = 0
            for (processedDays in 0 until totalDays) {
                currentCoroutineContext().ensureActive()
                val day = startDay.plusDays(processedDays.toLong())
                val steps =
                    StepAttribution.resolve(
                        day,
                        stepsMap,
                        stepsDeviceSelected = stepsDevice != null,
                        recomputeOnly = false,
                    )
                val result =
                    timedDay(day, today) {
                        recomputeSupport.inRecomputeTransaction {
                            recomputeSupport.recomputeDay(day, steps, prefs, contexts, runContext)
                        }
                    }
                if (result is Result.Failure) {
                    failureCount++
                    logFailedDay(day, today, result)
                    recomputeSupport.journalFailedDay(day, today)
                }
                onProgress?.invoke(ResyncPhase.RECOMPUTE, processedDays + 1, totalDays)
                yield()
            }
            failureCount
        }
    }

    // STARTED as well as COMPLETED: a log exported mid-day must show which day was in progress.
    private inline fun <T> timedDay(
        day: LocalDate,
        today: LocalDate,
        block: () -> T,
    ): T {
        val dayOffset = ChronoUnit.DAYS.between(today, day).toInt()
        val started =
            DiagnosticFields(
                dayOffsetFromToday = dayOffset,
                step = SyncStep.RECOMPUTE_DAY,
                status = SyncStatus.STARTED,
            )
        logI(TAG, started) { "Day $day: started" }
        return timedScoringStep(TAG, SyncStep.RECOMPUTE_DAY, dayOffset, block = block)
    }

    private fun logFailedDay(
        day: LocalDate,
        today: LocalDate,
        result: Result.Failure,
    ) {
        val fields =
            DiagnosticFields(
                dayOffsetFromToday = ChronoUnit.DAYS.between(today, day).toInt(),
                step = SyncStep.RECOMPUTE,
                status = SyncStatus.FAILED,
            )
        logI(TAG, fields) { "Day $day: FAILED - ${result.reason}" }
    }

    // PERF-002/WP-20/WP-22 on the daily path: fetch the workout-only/everyday-HR
    // TRIMP series and the RHR/HRV baseline sleep-session window ONCE for the whole
    // walk-forward, instead of every recomputed day independently re-querying its
    // own 84-/56-day lookback. Same batched-once shape as stepsMap above, and the
    // same contexts ResyncRangeUseCase already builds. Built over the *widened*
    // [startDay, today] range so a day absorbed from outcome.affectedDates
    // sees a complete series.
    private suspend fun buildWalkForwardContexts(
        startDay: LocalDate,
        window: DailySyncWindow,
        prefs: UserPreferences,
        runContext: ScoringRunContext,
    ): WalkForwardContexts {
        val today = window.today
        val zoneId = window.zoneId
        return WalkForwardContexts(
            trimp = recomputeSupport.buildWalkForwardTrimpContext(startDay, today, zoneId),
            baseline = recomputeSupport.buildWalkForwardBaselineContext(startDay, today, zoneId),
            // WP-27: prefetch historical seed impulses once for the whole
            // walk-forward (exact retained history). Mutable state accumulator, advanced once
            // per recomputed day in the chronological loop in [run].
            fatigue = recomputeSupport.buildWalkForwardFatigueContext(startDay, today, prefs, runContext),
            // PERF: fetch the wearable-VO2-Max series once for the whole walk-forward,
            // same batched-once shape as the contexts above.
            vo2Max = recomputeSupport.buildWalkForwardVo2MaxContext(startDay, today, zoneId),
            ras = recomputeSupport.buildWalkForwardRasContext(startDay, zoneId),
            logStepTimings = true,
        )
    }

    private companion object {
        const val TAG = "DailySyncUseCase"
    }
}
