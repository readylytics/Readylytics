package app.readylytics.health.core.database.domain.scoring.golden

import app.readylytics.health.core.database.data.local.RoomDirtyRangeStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.local.RoomTransactionRunner
import app.readylytics.health.core.database.testutil.FIXED_TEST_CLOCK
import app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.WalkForwardContexts
import app.readylytics.health.core.model.domain.sync.ScoringRunContext
import app.readylytics.health.core.scoring.domain.recompute.DailyRecomputeSupport
import app.readylytics.health.core.testing.FakeSettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One workout without heart rate used to leave its day, and every later day of a resync, unscored. */
@RunWith(AndroidJUnit4::class)
class WorkoutWithoutHeartRateWalkForwardTest {
    private val zoneId = ZoneId.of("Europe/Berlin")

    // GoldenFixtureDataBuilder needs at least 95 days.
    private val startDate = LocalDate.of(2024, 6, 1)
    private val endDate = startDate.plusDays(99)
    private val workoutDay = startDate.plusDays(40)

    private val prefs =
        UserPreferences(scoringZoneId = zoneId.id, installDate = startDate.minusDays(1).midnightMs(), age = 35)
    private lateinit var db: HealthDatabase

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java)
                .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `every day is scored and a second run changes nothing`() =
        runBlocking {
            val steps = GoldenFixtureDataBuilder(zoneId).build(db, startDate, endDate).stepsByDate
            reconcileSessionLinks(db, prefs, startDate..endDate, zoneId)
            recomputeAll(steps)
            val before = summaries()
            db.workoutDao().upsertAll(listOf(workoutWithoutHeartRate()))

            recomputeAll(steps)
            val first = summaries()

            assertEquals(100, first.size)
            assertEquals(before.map { it.sleepScore }, first.map { it.sleepScore })
            assertEquals(before.map { it.trimpWorkoutOnly }, first.map { it.trimpWorkoutOnly })
            assertEquals(before.map { it.residualFatigue }, first.map { it.residualFatigue })
            assertTrue(first.any { it.sleepScore != null }, "the fixture must produce sleep scores")
            assertTrue(first.last().residualFatigue != null, "fatigue must stay available after the workout")
            assertEquals("UNAVAILABLE", db.workoutDao().getByIds(listOf(ID)).single().modelTrimpQuality)

            recomputeAll(steps)
            assertEquals(first, summaries())
        }

    private suspend fun summaries() = db.dailySummaryDao().getAllSummaries().sortedBy { it.dateMidnightMs }

    private suspend fun recomputeAll(steps: Map<LocalDate, Long>) {
        val settingsRepo = FakeSettingsRepository(prefs)
        val support =
            DailyRecomputeSupport(
                createRealScoringRepository(db, settingsRepo),
                settingsRepo,
                RoomTransactionRunner(db),
                clock = FIXED_TEST_CLOCK,
                dirtyRangeStore = RoomDirtyRangeStore(db.dirtyRangeDao(), db.healthMutationStateDao()),
            )
        val runContext = ScoringRunContext.capture(prefs, startDate.atStartOfDay(zoneId).toInstant())
        val contexts =
            WalkForwardContexts(
                trimp = support.buildWalkForwardTrimpContext(startDate, endDate, zoneId),
                baseline = support.buildWalkForwardBaselineContext(startDate, endDate, zoneId),
                fatigue = support.buildWalkForwardFatigueContext(startDate, endDate, prefs, runContext),
            )
        generateSequence(startDate) { it.plusDays(1) }.takeWhile { !it.isAfter(endDate) }.forEach { day ->
            val result = support.recomputeDay(day, steps[day], prefs, contexts, runContext)
            assertTrue(result.isSuccess, "day $day was not scored: $result")
        }
    }

    private fun workoutWithoutHeartRate(): WorkoutRecordEntity {
        // Well away from the seeded workouts, so none of their samples fall into it.
        val startMs = workoutDay.midnightMs() + 14 * HOUR_MS
        return WorkoutRecordEntity(
            id = ID,
            startTime = startMs,
            endTime = startMs + HOUR_MS,
            exerciseType = "STRENGTH_TRAINING",
            durationMinutes = 60,
            zone1Minutes = 0f,
            zone2Minutes = 0f,
            zone3Minutes = 0f,
            zone4Minutes = 0f,
            zone5Minutes = 0f,
            trimp = 0f,
            avgHr = 0f,
        )
    }

    private fun LocalDate.midnightMs() = atStartOfDay(zoneId).toInstant().toEpochMilli()

    private companion object {
        const val ID = "without-hr"
        const val HOUR_MS = 3_600_000L
    }
}
