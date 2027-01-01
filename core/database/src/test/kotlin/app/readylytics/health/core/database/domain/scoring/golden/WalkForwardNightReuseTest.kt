package app.readylytics.health.core.database.domain.scoring.golden

import app.readylytics.health.core.database.data.local.RoomDirtyRangeStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.local.RoomTransactionRunner
import app.readylytics.health.core.database.testutil.FIXED_TEST_CLOCK
import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.model.SleepHrSample
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A daily sync must read each night once, not once per baseline window per day, and must score
 * exactly what the uncached path scores.
 */
@RunWith(AndroidJUnit4::class)
class WalkForwardNightReuseTest {
    private val zoneId: ZoneId = ZoneId.of("Europe/Berlin")
    private val firstNight: LocalDate = LocalDate.of(2024, 6, 1)
    private val today: LocalDate = firstNight.plusDays(119)
    private val oldestDay: LocalDate = today.minusDays(2)
    private val prefs =
        UserPreferences(
            scoringZoneId = zoneId.id,
            installDate = firstNight.minusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
            age = 35,
        )

    private lateinit var db: HealthDatabase
    private lateinit var reads: CountingHistoryRepository

    @Before
    fun setUp() =
        runBlocking<Unit> {
            db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java)
                    .build()
            GoldenFixtureDataBuilder(zoneId).build(db, firstNight, today)
        }

    @After
    fun tearDown() = db.close()

    @Test
    fun `calibrated days read each night once and score the same as without the cache`() =
        runBlocking<Unit> {
            linkHrvToNights()

            val uncached = scoreRecentDays(cached = false)
            val uncachedNights = reads.windowNights.size
            val cached = scoreRecentDays(cached = true)

            assertEquals(uncached, cached)
            assertNotNull(
                db.dailySummaryDao().getByDate(today.atStartOfDay(zoneId).toInstant().toEpochMilli())?.hrvMuMssd,
                "the fixture must reach the calibrated path",
            )
            assertEquals(reads.windowNights.distinct(), reads.windowNights, "a night was loaded twice")
            assertEquals(reads.heartRateNights.distinct(), reads.heartRateNights, "heart rate was loaded twice")
            assertTrue(uncachedNights > reads.windowNights.size * 5, "expected the uncached path to re-read nights")
            assertEquals(1, reads.fullHistoryScans)
        }

    @Test
    fun `calibrating days score the same as without the cache`() =
        runBlocking<Unit> {
            assertEquals(scoreRecentDays(cached = false), scoreRecentDays(cached = true))
            assertEquals(reads.windowNights.distinct(), reads.windowNights, "a night was loaded twice")
            assertEquals(reads.heartRateNights.distinct(), reads.heartRateNights, "heart rate was loaded twice")
        }

    /** Scores the last three days the way `DailyRecomputePhase` does and returns the stored rows. */
    private suspend fun scoreRecentDays(cached: Boolean): List<String> {
        val settings = FakeSettingsRepository(prefs)
        val repository =
            GoldenScoringRepositoryFactory(
                db,
                decorateHistory = { CountingHistoryRepository(it).also { counting -> reads = counting } },
                realRecommendation = true,
            ).create(settings)
        val support = DailyRecomputeSupport(
repository, settings, RoomTransactionRunner(db), FIXED_TEST_CLOCK,
dirtyRangeStore = RoomDirtyRangeStore(db.dirtyRangeDao(), db.healthMutationStateDao()),
)
        val runContext = ScoringRunContext.capture(prefs, today.atTime(9, 0).atZone(zoneId).toInstant())
        val fromMs = oldestDay.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val toMs = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        db.dailySummaryDao().clearFrozenBaselinesBetween(fromMs, toMs)
        val contexts =
            WalkForwardContexts(
                trimp = support.buildWalkForwardTrimpContext(oldestDay, today, zoneId),
                baseline =
                    support.buildWalkForwardBaselineContext(oldestDay, today, zoneId).takeIf { cached },
                fatigue = support.buildWalkForwardFatigueContext(oldestDay, today, prefs, runContext),
                vo2Max = support.buildWalkForwardVo2MaxContext(oldestDay, today, zoneId),
                ras = support.buildWalkForwardRasContext(oldestDay, zoneId),
            )
        for (day in listOf(oldestDay, oldestDay.plusDays(1), today)) {
            val result =
                support.inRecomputeTransaction { support.recomputeDay(day, 5_000L, prefs, contexts, runContext) }
            assertTrue(result is Result.Success, "$day: $result")
        }
        return db
            .dailySummaryDao()
            .getAllSummaries()
            .filter { it.dateMidnightMs in fromMs until toMs }
            .sortedBy { it.dateMidnightMs }
            .map { it.toString() }
    }

    /** The shared fixture leaves HRV unlinked, which keeps every day in calibration. */
    private suspend fun linkHrvToNights() {
        val nights = db.sleepSessionDao().getSince(0L).filter { it.durationMinutes > NAP_MAX_MINUTES }
        val linked =
            db.hrvDao().getSince(0L).mapNotNull { sample ->
                nights
                    .minByOrNull { kotlin.math.abs(it.startTime - sample.timestampMs) }
                    ?.let { sample.copy(recordType = "SLEEP", sessionId = it.id) }
            }
        db.hrvDao().upsertAll(linked)
    }

    private class CountingHistoryRepository(
        private val delegate: ScoringHistoryRepository,
    ) : ScoringHistoryRepository by delegate {
        /** Session ids of every baseline-window load, in order. */
        val windowNights = mutableListOf<String>()

        /** Session ids of every sleep heart rate load, in order. */
        val heartRateNights = mutableListOf<String>()
        var fullHistoryScans = 0

        // The current night's own HRV scoring read goes through another query.
        override suspend fun getSleepRmssdForSessionsMap(sessionIds: List<String>): Map<String, List<Float>> {
            windowNights += sessionIds
            return delegate.getSleepRmssdForSessionsMap(sessionIds)
        }

        override suspend fun getSleepHrProjectionForSessions(sessionIds: List<String>): List<SleepHrSample> {
            heartRateNights += sessionIds
            return delegate.getSleepHrProjectionForSessions(sessionIds)
        }

        override suspend fun countEligibleSleepDaysThrough(
            endDay: LocalDate,
            zoneId: ZoneId,
        ): Int? {
            fullHistoryScans++
            return delegate.countEligibleSleepDaysThrough(endDay, zoneId)
        }

        override suspend fun countEligibleSleepDaysThroughBatch(
            endDays: List<LocalDate>,
            zoneId: ZoneId,
        ): Map<LocalDate, Int?> {
            fullHistoryScans++
            return delegate.countEligibleSleepDaysThroughBatch(endDays, zoneId)
        }
    }

    private companion object {
        const val NAP_MAX_MINUTES = 200
    }
}
