package app.readylytics.health.core.database.data.repository

import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.HeartRateBaselines
import app.readylytics.health.core.scoring.domain.scoring.WakeRhrBaseline
import io.mockk.coEvery

/**
 * Makes a mocked [BaselineComputer] return [wakeRhrBpm] and [SLEEPING_HR_BPM] as the heart-rate
 * baselines: of every day, or only of the day starting at [dayStartMs].
 */
internal fun BaselineComputer.stubHeartRateBaselines(
    wakeRhrBpm: Float,
    dayStartMs: Long? = null,
) {
    coEvery {
        computeHeartRateBaselinesBetween(
            fromMs = if (dayStartMs == null) any() else eq(dayStartMs),
            toMs = any(),
            percentile = any(),
            restingHrWindow = any(),
            zoneId = any(),
            sleepDayPolicy = any(),
            prefetchedSessions = any(),
            nightCache = any(),
        )
    } returns HeartRateBaselines(WakeRhrBaseline(bpm = wakeRhrBpm, sigma = null), SLEEPING_HR_BPM)
}

private const val SLEEPING_HR_BPM = 60f
