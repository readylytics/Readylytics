package app.readylytics.health.core.database.data.repository

import app.readylytics.health.core.databaseschema.data.local.dao.HeartRateDao
import app.readylytics.health.core.model.domain.scoring.ScoringWorkout
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * DB-001: verifies `ScoringDayDataLoader.loadExerciseHrSamples` delegates to the new SQL-filtered
 * `getByTypeAndTimeRange("EXERCISE", ...)` and no longer pulls the full time range via
 * `getByTimeRange` to filter in Kotlin.
 */
class ScoringDayDataLoaderExerciseHrTest {
    private val heartRateDao = mockk<HeartRateDao>()

    private val loader =
        ScoringHeartRateDataLoader(
            heartRateDao = heartRateDao,
            minuteBucketDao = mockk(relaxed = true),
        )

    @Test
    fun `loadExerciseHrSamples queries only EXERCISE records via SQL filter`() =
        runTest {
            val workouts =
                listOf(
                    ScoringWorkout(id = "w1", startTime = 1_000L, endTime = 2_000L, exerciseType = "Run"),
                    ScoringWorkout(id = "w2", startTime = 5_000L, endTime = 9_000L, exerciseType = "Bike"),
                )
            coEvery { heartRateDao.getVisibleByTypeAndTimeRange("EXERCISE", 1_000L, 9_000L) } returns emptyList()

            loader.loadExerciseHrSamples(workouts)

            coVerify(exactly = 1) { heartRateDao.getVisibleByTypeAndTimeRange("EXERCISE", 1_000L, 9_000L) }
            coVerify(exactly = 0) { heartRateDao.getVisibleByTimeRange(any(), any()) }
        }
}
