package app.readylytics.health.workers

import app.readylytics.health.core.model.domain.sync.ResyncPhase
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Limits how often progress is stored and shown as a notification. A recompute reports every day,
 * which is a database write each time, and Android drops notification updates that come too fast.
 */
internal class ProgressThrottle(
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private var lastPhase: ResyncPhase? = null
    private var nextAllowed: TimeMark? = null

    /** The start and the end of every phase always pass. */
    fun shouldPublish(
        phase: ResyncPhase,
        current: Int,
        total: Int,
    ): Boolean {
        val isDue = phase != lastPhase || current >= total || nextAllowed?.hasPassedNow() != false
        if (isDue) {
            lastPhase = phase
            nextAllowed = timeSource.markNow() + INTERVAL
        }
        return isDue
    }

    private companion object {
        val INTERVAL = 500.milliseconds
    }
}
