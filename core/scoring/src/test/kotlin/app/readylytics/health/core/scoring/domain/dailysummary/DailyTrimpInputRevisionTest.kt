package app.readylytics.health.core.scoring.domain.dailysummary

import app.readylytics.health.core.model.domain.model.DomainHeartRateSample
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.LoadedWorkoutSamples
import app.readylytics.health.core.model.domain.repository.ScoringDayStore
import app.readylytics.health.core.model.domain.repository.ScoringHeartRateSource
import app.readylytics.health.core.model.domain.scoring.ScoringWorkout
import app.readylytics.health.core.model.domain.scoring.WorkoutHrQuality
import app.readylytics.health.core.scoring.domain.scoring.ComputeDailyTrimpUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeWorkoutTrimpUseCase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class DailyTrimpInputRevisionTest {
    private val loader = mockk<ScoringDayStore>()
    private val hrLoader = mockk<ScoringHeartRateSource>()
    private val computer =
        DailyTrimpComputer(loader, hrLoader, ComputeDailyTrimpUseCase(ComputeWorkoutTrimpUseCase()), mockk())
    private val context =
        mockk<ScoringDayContext>(relaxed = true) {
            every { prefs } returns UserPreferences()
            every { initialBaselines.hrMax } returns 190f
            every { initialBaselines.frozenHrMax } returns 190f
            every { initialBaselines.rhrBaselineValue } returns 55f
        }

    @Test
    fun `deleted HR invalidates a previously computed workout`() =
        runTest {
            val workout = workout()
            val original = score(workout, samples())
            assertTrue(original.dailyTrimpRaw > 0f)
            val cached = cached(workout, original)

            val afterDeletion = score(cached, emptyList())

            assertEquals(0f, afterDeletion.dailyTrimpRaw)
            assertEquals(WorkoutHrQuality.UNAVAILABLE, afterDeletion.workoutModelTrimpUpdates.single().quality)
            assertNull(afterDeletion.workoutModelTrimpUpdates.single().modelTrimp)
            assertNotEquals(
                cached.modelTrimpSourceRevision,
                afterDeletion.workoutModelTrimpUpdates.single().sourceRevision,
            )
        }

    @Test
    fun `workout edits invalidate prior zero duration result without HR`() =
        runTest {
            val workout = workout().copy(endTime = 0L)
            val cached = cached(workout, score(workout, emptyList()))

            val afterEdit = score(cached.copy(endTime = 60_000L), emptyList())

            assertEquals(WorkoutHrQuality.UNAVAILABLE, afterEdit.workoutModelTrimpUpdates.single().quality)
            assertNotEquals(cached.modelTrimpSourceRevision, afterEdit.workoutModelTrimpUpdates.single().sourceRevision)
        }

    private suspend fun score(
        workout: ScoringWorkout,
        samples: List<DomainHeartRateSample>,
    ): DailyTrimpComputer.ProcessedWorkoutDay {
        coEvery { loader.loadWorkouts(any(), any()) } returns listOf(workout)
        coEvery { hrLoader.loadExerciseHrSamples(any()) } returns samples
        coEvery { hrLoader.loadWorkoutSamplesWithQuality(any(), any()) } returns
            LoadedWorkoutSamples(
                samples,
                if (samples.isEmpty()) WorkoutHrQuality.UNAVAILABLE else WorkoutHrQuality.RAW,
            )
        return computer.processWorkouts(context)
    }

    private fun cached(
        workout: ScoringWorkout,
        result: DailyTrimpComputer.ProcessedWorkoutDay,
    ): ScoringWorkout {
        val update = result.workoutModelTrimpUpdates.single()
        return workout.copy(
            modelTrimp = update.modelTrimp,
            modelTrimpSourceRevision = update.sourceRevision,
            modelTrimpSnapshotId = update.scoringSnapshotId,
            modelTrimpAlgorithmRevision = update.algorithmRevision,
            modelTrimpQuality = update.quality.name,
        )
    }

    private fun workout() =
        ScoringWorkout(
            id = "workout",
            startTime = 0L,
            endTime = 120_000L,
            exerciseType = "RUNNING",
        )

    private fun samples() =
        listOf(0L, 60_000L, 120_000L).map { time ->
            DomainHeartRateSample(time = Instant.ofEpochMilli(time), beatsPerMinute = 130)
        }
}
