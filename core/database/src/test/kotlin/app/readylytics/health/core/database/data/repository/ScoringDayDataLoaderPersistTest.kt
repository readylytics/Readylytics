package app.readylytics.health.core.database.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.scoring.DayAssembly
import app.readylytics.health.core.model.domain.scoring.WorkoutHrQuality
import app.readylytics.health.core.scoring.domain.scoring.ComputeDailyTrimpUseCase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

/** Scoring sees only part of a workout row, so saving its result must not disturb the rest. */
@RunWith(RobolectricTestRunner::class)
class ScoringDayDataLoaderPersistTest {
    private val database =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java).build()
    private val loader =
        ScoringDayDataLoader(database.workoutDao(), database.sleepSessionDao(), database.dailySummaryDao())
    private val assembly = DayAssembly.Computed(DailySummary(date = LocalDate.of(2026, 5, 1)))

    @After
    fun closeDatabase() = database.close()

    @Test
    fun `saving model TRIMP changes only the model TRIMP columns`() =
        runBlocking {
            val updated = fullWorkout("updated")
            val untouched = fullWorkout("untouched")
            database.workoutDao().upsertAll(listOf(updated, untouched))

            loader.persistDayAssembly(assembly, ZoneOffset.UTC, listOf(update("updated")))

            val expected =
                updated.copy(
                    modelTrimp = 99f,
                    modelTrimpQuality = WorkoutHrQuality.WARM_APPROXIMATE.name,
                    modelTrimpSourceRevision = 7L,
                    modelTrimpSnapshotId = "new-snapshot",
                    modelTrimpAlgorithmRevision = 8,
                )
            assertEquals(expected, database.workoutDao().getById("updated"))
            assertEquals(untouched, database.workoutDao().getById("untouched"))
        }

    @Test
    fun `an update for a workout that no longer exists does not bring it back`() =
        runBlocking {
            loader.persistDayAssembly(assembly, ZoneOffset.UTC, listOf(update("deleted")))

            assertNull(database.workoutDao().getById("deleted"))
        }

    private fun update(id: String) =
        ComputeDailyTrimpUseCase.WorkoutModelTrimpUpdate(
            workoutId = id,
            modelTrimp = 99f,
            quality = WorkoutHrQuality.WARM_APPROXIMATE,
            sourceRevision = 7L,
            scoringSnapshotId = "new-snapshot",
            algorithmRevision = 8,
        )

    /** Every column holds a non-default value, so a dropped one shows up as a difference. */
    private fun fullWorkout(id: String) =
        WorkoutRecordEntity(
            id = id,
            startTime = 1_000L,
            endTime = 61_000L,
            exerciseType = "RUNNING",
            durationMinutes = 1,
            zone1Minutes = 1f,
            zone2Minutes = 2f,
            zone3Minutes = 3f,
            zone4Minutes = 4f,
            zone5Minutes = 5f,
            trimp = 40f,
            avgHr = 140f,
            deviceName = "Watch",
            modelTrimp = 50f,
            totalDistanceMeters = 5_000f,
            avgSpeedKmh = 10f,
            elevationGainMeters = 120f,
            routeState = "AVAILABLE",
            modelTrimpSourceRevision = 1L,
            modelTrimpSnapshotId = "old-snapshot",
            modelTrimpAlgorithmRevision = 2,
            modelTrimpQuality = WorkoutHrQuality.RAW.name,
        )
}
