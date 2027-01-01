package app.readylytics.health.core.database.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A workout without heart rate is evaluated but never filled, so no gate may wait for it. */
@RunWith(AndroidJUnit4::class)
class WorkoutBackfillGateTest {
    private lateinit var database: HealthDatabase

    @Before
    fun setUp() {
        database =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a workout evaluated without heart rate blocks no gate`() =
        runTest {
            database.workoutDao().upsertAll(listOf(workout("no-hr", quality = "UNAVAILABLE")))

            assertEquals(listOf(0, 0, 0), gateCounts())
        }

    @Test
    fun `a workout never evaluated blocks every gate`() =
        runTest {
            database.workoutDao().upsertAll(listOf(workout("new", quality = null)))

            assertEquals(listOf(1, 1, 1), gateCounts())
        }

    private suspend fun gateCounts() =
        with(database.workoutDao()) {
            listOf(countUnbackfilledBefore(0, 10_000), countUnbackfilledThrough(0, 10_000), countUnbackfilledSince(0))
        }

    private fun workout(
        id: String,
        quality: String?,
    ) = WorkoutRecordEntity(
        id = id,
        startTime = 1_000,
        endTime = 2_000,
        exerciseType = "RUNNING",
        durationMinutes = 1,
        zone1Minutes = 0f,
        zone2Minutes = 0f,
        zone3Minutes = 0f,
        zone4Minutes = 0f,
        zone5Minutes = 0f,
        trimp = 0f,
        avgHr = 0f,
        modelTrimpQuality = quality,
    )
}
