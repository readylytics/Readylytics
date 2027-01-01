package app.readylytics.health.core.database.domain.scoring

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.domain.scoring.golden.GoldenScoringRepositoryFactory
import app.readylytics.health.core.database.domain.scoring.golden.GoldenSleepFixtures
import app.readylytics.health.core.databaseschema.data.local.entity.HealthSourceRecordEntity
import app.readylytics.health.core.databaseschema.data.local.entity.HeartRateRecordEntity
import app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity
import app.readylytics.health.core.model.domain.preferences.PhysiologyProfile
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.scoring.WorkoutHrQuality
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringRepositoryImpl
import app.readylytics.health.core.testing.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Readiness reads the training load as it stood on waking: a day's own workout leaves it unchanged
 * and reaches it the next day, while Load Score and Training Readiness react at once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ReadinessFixedAtWakeTest {
    private val zoneId: ZoneId = ZoneId.of("Europe/Berlin")
    private val today: LocalDate = LocalDate.of(2026, 6, 15)
    private val tomorrow: LocalDate = today.plusDays(1)

    private lateinit var db: HealthDatabase
    private lateinit var repo: ScoringRepositoryImpl

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        val prefs =
            UserPreferences(
                scoringZoneId = zoneId.id,
                installDate = startMs(today.minusDays(HISTORY_DAYS.toLong())),
                physiologyProfile = PhysiologyProfile.ACTIVE,
                maxHeartRate = 190,
                age = 32,
            )
        repo = GoldenScoringRepositoryFactory(db).create(FakeSettingsRepository(prefs))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `a workout leaves the same day's readiness unchanged and lowers the next day's`() =
        runTest {
            seedHistory()
            // Morning sync, before the workout.
            repo.computeAndPersistDailySummary(today)
            val restDay = repo.computeDailySummary(today)
            val dayAfterRest = repo.computeDailySummary(tomorrow)

            seedHardWorkoutToday()
            // Recalculation after the workout, as the next sync would run it.
            repo.computeAndPersistDailySummary(today)
            val trainingDay = repo.computeDailySummary(today)
            val dayAfterTraining = repo.computeDailySummary(tomorrow)

            assertNotNull(restDay.readinessWorkoutOnly)
            assertEquals(restDay.readinessWorkoutOnly, trainingDay.readinessWorkoutOnly)
            assertEquals(restDay.readinessEverydayHr, trainingDay.readinessEverydayHr)

            assertTrue(trainingDay.loadScoreWorkoutOnly!! < restDay.loadScoreWorkoutOnly!!)
            assertTrue(trainingDay.trainingReadinessWorkoutOnly!! < restDay.trainingReadinessWorkoutOnly!!)
            assertTrue(dayAfterTraining.readinessWorkoutOnly!! < dayAfterRest.readinessWorkoutOnly!!)
        }

    /** Calibrated sleep up to [tomorrow] plus a steady workout every other day before [today]. */
    private suspend fun seedHistory() {
        GoldenSleepFixtures(db, tomorrow, zoneId).seedCalibratedHistory(days = HISTORY_DAYS)
        db.workoutDao().upsertAll(
            (2..HISTORY_DAYS step 2).map { daysAgo ->
                workout("history_$daysAgo", today.minusDays(daysAgo.toLong()), trimp = 50f).copy(
                    modelTrimp = 50f,
                    modelTrimpQuality = WorkoutHrQuality.RAW.name,
                )
            },
        )
    }

    private suspend fun seedHardWorkoutToday() {
        val workout = workout("hard_today", today, trimp = 250f)
        db.workoutDao().upsertAll(listOf(workout))
        db.sourceRecordDao().insertAll(
            listOf(
                HealthSourceRecordEntity(
                    id = WORKOUT_SOURCE_REF,
                    sourceRecordId = "hard_today_hr",
                    recordType = "HEART_RATE",
                    createdAtMs = 0L,
                ),
            ),
        )
        db.heartRateDao().upsertAll(
            (0..WORKOUT_MINUTES).map { minute ->
                HeartRateRecordEntity(
                    sourceRecordRef = WORKOUT_SOURCE_REF,
                    timestampMs = workout.startTime + minute * MINUTE_MS,
                    beatsPerMinute = 170,
                    recordType = "EXERCISE",
                    sessionId = workout.id,
                    deviceName = "Pixel",
                )
            },
        )
    }

    private fun workout(
        id: String,
        date: LocalDate,
        trimp: Float,
    ): WorkoutRecordEntity {
        val start = date.atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
        return WorkoutRecordEntity(
            id = id,
            startTime = start,
            endTime = start + WORKOUT_MINUTES * MINUTE_MS,
            exerciseType = "RUNNING",
            durationMinutes = WORKOUT_MINUTES,
            zone1Minutes = 0f,
            zone2Minutes = 0f,
            zone3Minutes = 0f,
            zone4Minutes = WORKOUT_MINUTES.toFloat(),
            zone5Minutes = 0f,
            trimp = trimp,
            avgHr = 170f,
        )
    }

    private fun startMs(date: LocalDate): Long = date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    private companion object {
        const val HISTORY_DAYS = 60
        const val WORKOUT_MINUTES = 120
        const val MINUTE_MS = 60_000L
        const val WORKOUT_SOURCE_REF = 5000L
    }
}
