package app.readylytics.health.core.database.data.repository

import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.WakeRhrBaseline
import io.mockk.coEvery

/**
 * Makes a mocked [BaselineComputer] return [bpm] as the wake-up RHR baseline: of every day, or only
 * of the day starting at [dayStartMs].
 */
internal fun BaselineComputer.stubWakeRhrBaseline(
    bpm: Float,
    dayStartMs: Long? = null,
) {
    coEvery {
        computeWakeRhrBaselineBetween(
            fromMs = if (dayStartMs == null) any() else eq(dayStartMs),
            toMs = any(),
            percentile = any(),
            restingHrWindow = any(),
            zoneId = any(),
            sleepDayPolicy = any(),
            prefetchedSessions = any(),
            baselineContext = any(),
            sourceGen = any(),
            snapshotId = any(),
        )
    } returns WakeRhrBaseline(bpm = bpm, sigma = null)
}
