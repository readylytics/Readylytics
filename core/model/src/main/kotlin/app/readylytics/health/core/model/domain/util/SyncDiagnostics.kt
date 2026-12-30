package app.readylytics.health.core.model.domain.util

import app.readylytics.health.core.model.domain.model.Result
import java.time.Clock
import kotlin.time.TimeSource

/**
 * The timed stages of a sync run, in execution order, then the parts of one [RECOMPUTE_DAY].
 * Log-only: never persisted or shown in the UI.
 */
enum class SyncStep {
    CHANGES,
    INGEST_TODAY,
    INGEST_BACK_DAY,
    INGEST_HISTORY,
    PRUNE,
    RECONCILE,
    STEP_COUNTS,
    SCORING_CONTEXT,
    RECOMPUTE,

    /** One day of [RECOMPUTE], including its commit. */
    RECOMPUTE_DAY,

    /** Day context: stored summary, resting-HR baseline and scoring config. */
    DAY_BASELINES,
    DAY_WORKOUTS,
    DAY_EVERYDAY_LOAD,
    DAY_SCORES,
    DAY_RECOMMENDATION,

    /** Part of [DAY_RECOMMENDATION]: classifying the past workouts it can show as examples. */
    EXAMPLE_WORKOUTS,
    DAY_SAVE,

    /** Loading heart rate and HRV of nights not yet cached for this run. */
    NIGHT_HISTORY,

    /** The full-history scan for how many nights count toward calibration. */
    ELIGIBLE_NIGHTS,
}

/** How a sync run, or one [SyncStep] of it, stands. Lets a release log tell a stall from an outcome. */
enum class SyncStatus {
    STARTED,
    COMPLETED,
    PARTIAL_FAILURE,
    FAILED,
    DEFERRED,
    CANCELLED,
    PERMISSION_LOST,
    HISTORICAL_RESYNC_REQUIRED,
    SKIPPED,
}

/** The Health Connect platform error codes, by name. */
enum class HealthConnectErrorCode {
    UNKNOWN,
    INTERNAL,
    INVALID_ARGUMENT,
    IO,
    SECURITY,
    REMOTE,
    DATA_SYNC_IN_PROGRESS,
    RATE_LIMIT_EXCEEDED,
    UNSUPPORTED_OPERATION,
}

/** Milliseconds since [startedAtMs], bounded to a non-negative Int in case the wall clock moved. */
fun Clock.elapsedMsSince(startedAtMs: Long): Int = (millis() - startedAtMs).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

/**
 * Runs [block] and logs its duration at INFO, so release logs keep it. Nothing is logged when
 * [block] throws or returns non-locally: the caller logs that outcome, and the last logged step
 * already identifies where the run stopped.
 */
inline fun <T> Clock.timedSyncStep(
    component: String,
    step: SyncStep,
    block: () -> T,
): T {
    val startedAtMs = millis()
    val result = block()
    val durationMs = elapsedMsSince(startedAtMs)
    val status = if (result is Result.Failure) SyncStatus.FAILED else SyncStatus.COMPLETED
    logI(component, DiagnosticFields(step = step, status = status, durationMs = durationMs)) {
        "$step finished in ${durationMs}ms: $status"
    }
    return result
}

/**
 * [timedSyncStep] for the scoring code, which has no [Clock] of its own: elapsed time needs none.
 * Nothing is logged when [enabled] is false or [block] took less than [minDurationMs].
 */
inline fun <T> timedScoringStep(
    component: String,
    step: SyncStep,
    dayOffsetFromToday: Int? = null,
    enabled: Boolean = true,
    minDurationMs: Int = 0,
    block: () -> T,
): T {
    val startedAt = TimeSource.Monotonic.markNow()
    val result = block()
    val durationMs = startedAt.elapsedNow().inWholeMilliseconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    if (enabled && durationMs >= minDurationMs) {
        val fields =
            DiagnosticFields(
                dayOffsetFromToday = dayOffsetFromToday,
                step = step,
                status = SyncStatus.COMPLETED,
                durationMs = durationMs,
            )
        logI(component, fields) { "$step finished in ${durationMs}ms" }
    }
    return result
}

/** Logs the closing [status] of a sync run with its total duration. */
fun Clock.logSyncOutcome(
    component: String,
    status: SyncStatus,
    startedAtMs: Long,
) {
    logI(component, DiagnosticFields(status = status, durationMs = elapsedMsSince(startedAtMs))) {
        "Sync run finished: $status"
    }
}
