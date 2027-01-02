package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.domain.model.getOrNull
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.scoring.domain.calculation.MAX_ZONE_SEGMENT_MS
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** A reading must not count for time in which the sensor recorded nothing. */
class ComputeWorkoutTrimpGapTest {
    private val useCase = ComputeWorkoutTrimpUseCase()
    private val minuteMs = 60_000L
    private val capMinutes = (MAX_ZONE_SEGMENT_MS / minuteMs).toInt()

    @Test
    fun `a dropout in the middle counts only up to the limit`() {
        val dense = minutes(0..60).map { sample(it) }
        val dropout = minutes(0..10).map { sample(it) } + minutes(50..60).map { sample(it) }

        // 10 min before the gap, the capped gap itself, and 10 min after it.
        assertEquals(trimpOf(60, dense) * (20 + capMinutes) / 60f, trimpOf(60, dropout), TOLERANCE)
    }

    @Test
    fun `a strap lost early does not carry its last reading to the end`() {
        val dense = minutes(0..60).map { sample(it) }
        val lost = minutes(0..5).map { sample(it) }

        assertEquals(trimpOf(60, dense) * (5 + capMinutes) / 60f, trimpOf(60, lost), TOLERANCE)
    }

    @Test
    fun `a late first reading does not count for the whole time before it`() {
        val dense = minutes(0..60).map { sample(it) }
        val late = minutes(40..60).map { sample(it) }

        assertEquals(trimpOf(60, dense) * (capMinutes + 20) / 60f, trimpOf(60, late), TOLERANCE)
    }

    @Test
    fun `a gap of exactly the limit is counted in full`() {
        val atLimit = (0..60 step capMinutes).map { sample(it) }
        val dense = minutes(0..60).map { sample(it) }

        assertEquals(trimpOf(60, dense), trimpOf(60, atLimit), TOLERANCE)
    }

    private fun minutes(range: IntRange) = range.toList()

    private fun sample(minute: Int) =
        ComputeWorkoutTrimpUseCase.HeartRateSample(Instant.ofEpochMilli(minute * minuteMs), bpm = 170)

    private fun trimpOf(
        durationMinutes: Int,
        samples: List<ComputeWorkoutTrimpUseCase.HeartRateSample>,
    ): Float =
        requireNotNull(
            useCase
                .execute(
                    workoutStartTime = 0L,
                    workoutEndTime = durationMinutes * minuteMs,
                    workoutAvgHr = 170f,
                    samples = samples,
                    prefs = UserPreferences(),
                    restingHrBaseline = 55f,
                    frozenHrMax = 190f,
                ).getOrNull(),
        )

    private companion object {
        const val TOLERANCE = 0.05f
    }
}
