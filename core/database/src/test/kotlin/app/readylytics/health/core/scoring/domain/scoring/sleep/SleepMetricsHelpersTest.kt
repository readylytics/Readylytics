package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.database.data.mapper.SleepSessionMapper
import app.readylytics.health.core.database.testutil.createScoringHistoryRepositoryForTest
import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.HeartRateDao
import app.readylytics.health.core.databaseschema.data.local.dao.HrvDao
import app.readylytics.health.core.databaseschema.data.local.dao.MinuteBucketDao
import app.readylytics.health.core.databaseschema.data.local.dao.SleepHrSample
import app.readylytics.health.core.databaseschema.data.local.dao.SleepSessionDao
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import app.readylytics.health.core.scoring.domain.scoring.ScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.sleep.CoreRecoveryInput
import app.readylytics.health.core.scoring.domain.scoring.sleep.CurrentNightHrvResolver
import app.readylytics.health.core.scoring.domain.scoring.sleep.HrCoverageValidator
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepNadirAnalyzer
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepPercentileRhrCalculator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import app.readylytics.health.core.model.domain.model.HeartRateRecord as HeartRateRecordEntity
import app.readylytics.health.core.model.domain.model.SleepSession as SleepSessionEntity

private const val DELTA = 0.5f

class CurrentNightHrvResolverTest {
    private val heartRateDao = mockk<HeartRateDao>(relaxed = true)
    private val hrvDao = mockk<HrvDao>()
    private val sleepSessionDao = mockk<SleepSessionDao>(relaxed = true)
    private val dailySummaryDao = mockk<DailySummaryDao>(relaxed = true)
    private val minuteBucketDao = mockk<MinuteBucketDao>(relaxed = true)
    private val scoringHistoryRepository =
        createScoringHistoryRepositoryForTest(heartRateDao, hrvDao, sleepSessionDao, dailySummaryDao, minuteBucketDao)
    private val resolver = CurrentNightHrvResolver(scoringHistoryRepository)

    @Test
    fun `resolve_sessionHrvPresent_returnsSessionSamples`() =
        runTest {
            val session = mockSession(id = "1")
            val samples = listOf(30f, 35f, 40f)

            coEvery { hrvDao.getSleepRmssdForSession("1") } returns samples
            coEvery { hrvDao.getRmssdInTimeRange(any(), any()) } returns emptyList()

            val result = resolver.resolve(session)

            assertEquals(samples, result.samples)
            assertEquals(35f, result.mean, DELTA)
        }

    @Test
    fun `resolve_sessionHrvEmpty_fallsBackToTimeRange`() =
        runTest {
            val session = mockSession(id = "1", startTime = 1000L, endTime = 5000L)
            val samples = listOf(28f, 32f)

            coEvery { hrvDao.getSleepRmssdForSession("1") } returns emptyList()
            coEvery { hrvDao.getRmssdInTimeRange(1000L, 5000L) } returns samples

            val result = resolver.resolve(session)

            assertEquals(samples, result.samples)
            assertEquals(30f, result.mean, DELTA)
        }

    @Test
    fun `resolve_allEmpty_returnsMeanZero`() =
        runTest {
            val session = mockSession(id = "1")

            coEvery { hrvDao.getSleepRmssdForSession("1") } returns emptyList()
            coEvery { hrvDao.getRmssdInTimeRange(any(), any()) } returns emptyList()

            val result = resolver.resolve(session)

            assertEquals(emptyList<Float>(), result.samples)
            assertEquals(0f, result.mean, DELTA)
        }

    @Test
    fun `resolve_allEmpty_meanIsDeterministic_regardlessOfDbContent`() =
        runTest {
            // Verifies that no fallback to stored summaries exists: result must be 0f
            // regardless of what daily summaries are in the DB.
            val session = mockSession(id = "1")

            coEvery { hrvDao.getSleepRmssdForSession("1") } returns emptyList()
            coEvery { hrvDao.getRmssdInTimeRange(any(), any()) } returns emptyList()

            val result = resolver.resolve(session)

            assertEquals(emptyList<Float>(), result.samples)
            assertEquals(0f, result.mean, DELTA)
        }
}

class SleepPercentileRhrCalculatorTest {
    private val heartRateDao = mockk<HeartRateDao>()
    private val hrvDao = mockk<HrvDao>(relaxed = true)
    private val sleepSessionDao = mockk<SleepSessionDao>()
    private val dailySummaryDao = mockk<DailySummaryDao>(relaxed = true)
    private val minuteBucketDao = mockk<MinuteBucketDao>(relaxed = true)
    private val scoringHistoryRepository =
        createScoringHistoryRepositoryForTest(heartRateDao, hrvDao, sleepSessionDao, dailySummaryDao, minuteBucketDao)
    private val collector = SleepPercentileRhrCalculator(scoringHistoryRepository)

    @Test
    fun `collect_historicRecordsPresent_computesBaselineAndRatio`() =
        runTest {
            val session = mockSession(id = "1", endTime = 10000L)
            val dayMidnight = Instant.parse("2026-05-16T00:00:00Z")

            coEvery { sleepSessionDao.getBetween(any(), any()) } returns
                listOf(
                    mockSession(id = "1", endTime = 10000L),
                    mockSession(id = "2", endTime = 9000L),
                ).map(SleepSessionMapper::toEntity)
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) } returns
                listOf(
                    SleepHrSample(sessionId = "1", beatsPerMinute = 55),
                    SleepHrSample(sessionId = "1", beatsPerMinute = 60),
                    SleepHrSample(sessionId = "2", beatsPerMinute = 50),
                )

            val result = collector.collect(session, dayMidnight)

            assertEquals(55, result.currentRestingHr)
            assertEquals(50, result.restingHrBaseline)
            assertEquals(1.1f, result.restingHrRatio!!, DELTA)
        }

    @Test
    fun `collect_noHistoricRecords_baselineNull`() =
        runTest {
            val session = mockSession(id = "1")
            val dayMidnight = Instant.parse("2026-05-16T00:00:00Z")

            coEvery { sleepSessionDao.getBetween(any(), any()) } returns
                listOf(session).map(SleepSessionMapper::toEntity)
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) } returns emptyList()

            val result = collector.collect(session, dayMidnight)

            assertNull(result.currentRestingHr)
            assertNull(result.restingHrBaseline)
            assertNull(result.restingHrRatio)
        }

    @Test
    fun `collect_currentWindowEmpty_currentRestingHrNull`() =
        runTest {
            val session = mockSession(id = "1", endTime = 10000L)
            val dayMidnight = Instant.parse("2026-05-16T00:00:00Z")

            coEvery { sleepSessionDao.getBetween(any(), any()) } returns
                listOf(
                    mockSession(id = "1", endTime = 10000L),
                    mockSession(id = "2", endTime = 9000L),
                ).map(SleepSessionMapper::toEntity)
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) } returns
                listOf(
                    SleepHrSample(sessionId = "2", beatsPerMinute = 50),
                )

            val result = collector.collect(session, dayMidnight)

            assertNull(result.currentRestingHr)
            assertEquals(50, result.restingHrBaseline)
        }

    @Test
    fun `collect_variousPercentileSettings_selectsCorrectBpmValue`() =
        runTest {
            val session = mockSession(id = "1", endTime = 10000L)
            val dayMidnight = Instant.parse("2026-05-16T00:00:00Z")

            coEvery { sleepSessionDao.getBetween(any(), any()) } returns
                listOf(session).map(SleepSessionMapper::toEntity)

            // Provide 10 heart rate records for the current window: bpm values from 50 to 59
            val records =
                (0..9).map { i ->
                    SleepHrSample(sessionId = "1", beatsPerMinute = 50 + i)
                }
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) } returns records

            // Test default percentile = 5.
            // S = 10. index = ((5 / 100.0) * (10 - 1)).toInt() = (0.05 * 9).toInt() = 0.
            // Expected: 50.
            val resultDefault = collector.collect(session, dayMidnight, percentile = 5)
            assertEquals(50, resultDefault.currentRestingHr)

            // Test percentile = 12.
            // index = ((12 / 100.0) * 9).toInt() = (1.08).toInt() = 1.
            // Expected: 51.
            val resultTwelve = collector.collect(session, dayMidnight, percentile = 12)
            assertEquals(51, resultTwelve.currentRestingHr)

            // Test percentile = 15.
            // index = ((15 / 100.0) * 9).toInt() = (1.35).toInt() = 1.
            // Expected: 51.
            val resultFifteen = collector.collect(session, dayMidnight, percentile = 15)
            assertEquals(51, resultFifteen.currentRestingHr)
        }

    @Test
    fun `collect_currentRestingHr_identicalRegardlessOfExtraSessionsInDb`() =
        runTest {
            // Regression: currentRestingHr must be deterministic for session X
            // regardless of how many other sessions exist in the DB (1y vs 10y retention).
            val session = mockSession(id = "target", endTime = 10000L)
            val dayMidnight = Instant.parse("2026-05-21T00:00:00Z")
            val targetHrSamples = (50..59).map { SleepHrSample(sessionId = "target", beatsPerMinute = it) }

            // Minimal DB: only target session
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns
                listOf(session).map(SleepSessionMapper::toEntity)
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(listOf("target")) } returns targetHrSamples

            val resultMinimal = collector.collect(session, dayMidnight)

            // Full DB: target session + 50 extra sessions with different HR profiles
            val extraSessions = (1..50).map { mockSession(id = "extra-$it", endTime = (it * 100).toLong()) }
            val extraHrSamples =
                extraSessions.flatMap { s ->
                    (70..79).map { SleepHrSample(sessionId = s.id, beatsPerMinute = it) }
                }
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns
                (extraSessions + session).map(SleepSessionMapper::toEntity)
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) } returns
                (targetHrSamples + extraHrSamples)

            val resultFull = collector.collect(session, dayMidnight)

            assertEquals(
                "currentRestingHr must not depend on other sessions in the DB",
                resultMinimal.currentRestingHr,
                resultFull.currentRestingHr,
            )
        }

    @Test
    fun `collect_withNightCache_matchesUncachedAndReadsEachNightOnce`() =
        runTest {
            val dayMidnight = Instant.parse("2026-05-16T00:00:00Z")
            val bpmByNight =
                mapOf(
                    "core-1" to listOf(48, 52, 61),
                    "core-2" to listOf(47, 55),
                    "history-1" to listOf(50, 51, 58),
                    "history-2" to listOf(44),
                    "outside-window" to listOf(43, 49),
                )
            val windowNights =
                listOf("core-1", "core-2", "history-1", "history-2", "history-empty").map { mockSession(id = it) }
            val currentIds = setOf("core-1", "core-2", "outside-window")
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns windowNights.map(SleepSessionMapper::toEntity)
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) } answers {
                firstArg<List<String>>().flatMap { id ->
                    bpmByNight[id].orEmpty().map { SleepHrSample(sessionId = id, beatsPerMinute = it) }
                }
            }
            coEvery { heartRateDao.getVisibleSleepHrSummaryForSessions(any()) } returns emptyList()
            coEvery { hrvDao.getSleepRmssdForSessionsMap(any()) } returns emptyMap()
            val cache = WalkForwardBaselineContext(windowNights, scoringHistoryRepository)

            suspend fun collect(context: WalkForwardBaselineContext?) =
                collector.collect(
                    session = windowNights.first(),
                    dayMidnight = dayMidnight,
                    percentile = 15,
                    currentSessionIds = currentIds,
                    baselineContext = context,
                    sourceGen = 7L,
                    snapshotId = "snapshot",
                )

            val uncached = collect(context = null)
            assertEquals(47, uncached.currentRestingHr)
            assertEquals(47, uncached.restingHrBaseline)
            assertEquals(uncached, collect(cache))
            assertEquals(uncached, collect(cache))

            coVerify(exactly = 1) {
                heartRateDao.getVisibleSleepHrProjectionForSessions(windowNights.map { it.id })
            }
        }
}

class SleepNadirAnalyzerTest {
    private val heartRateDao = mockk<HeartRateDao>()
    private val hrvDao = mockk<HrvDao>(relaxed = true)
    private val sleepSessionDao = mockk<SleepSessionDao>(relaxed = true)
    private val dailySummaryDao = mockk<DailySummaryDao>(relaxed = true)
    private val minuteBucketDao = mockk<MinuteBucketDao>(relaxed = true)
    private val scoringHistoryRepository =
        createScoringHistoryRepositoryForTest(heartRateDao, hrvDao, sleepSessionDao, dailySummaryDao, minuteBucketDao)
    private val scoringCalculator = mockk<ScoringCalculator>()
    private val analyzer = SleepNadirAnalyzer(scoringCalculator)

    @Test
    fun `analyze_nadirInLastThird_isLateTrue`() =
        runTest {
            val session =
                mockSession(
                    id = "1",
                    startTime = 1000L,
                    endTime = 1000L + 480 * 60_000L,
                    durationMinutes = 480,
                    endZoneOffsetSeconds = 0,
                )
            val historical = listOf(mockSession(endZoneOffsetSeconds = 0, endTime = 500L))

            coEvery { heartRateDao.getMinHrTimestamp("1") } returns 2000L
            coEvery {
                scoringCalculator.isLateNadir(2000L, 1000L, 480)
            } returns true

            val result = analyzer.analyze(coreOf(session, historical), minHrTimestamp = 2000L)

            assertTrue(result.isLateNadir)
            assertFalse(result.isTimezoneJump)
        }

    @Test
    fun `analyze_timezoneJump_suppressesLateNadir`() =
        runTest {
            val session =
                mockSession(
                    id = "1",
                    startTime = 1000L,
                    endTime = 1000L + 480 * 60_000L,
                    durationMinutes = 480,
                    endZoneOffsetSeconds = 7200,
                )
            val historical = listOf(mockSession(endZoneOffsetSeconds = 0, endTime = 500L))

            coEvery { heartRateDao.getMinHrTimestamp("1") } returns 2000L
            coEvery {
                scoringCalculator.isLateNadir(2000L, 1000L, 480)
            } returns true

            val result = analyzer.analyze(coreOf(session, historical), minHrTimestamp = 2000L)

            assertFalse(result.isLateNadir)
            assertTrue(result.isTimezoneJump)
        }

    @Test
    fun `analyze_noPreviousSession_noTimezoneJump`() =
        runTest {
            val session = mockSession(id = "1", endZoneOffsetSeconds = 3600)

            coEvery { heartRateDao.getMinHrTimestamp("1") } returns null

            val result = analyzer.analyze(coreOf(session, emptyList()), minHrTimestamp = null)

            assertFalse(result.isLateNadir)
            assertFalse(result.isTimezoneJump)
        }
}

/**
 * WP-14/C4: mirrors the pre-C4 "most recent historical session" offset lookup this test suite
 * exercised, expressed as [CoreRecoveryInput] -- [session] becomes its own single-segment core, and
 * [historical]'s latest-ending entry (if any) supplies [CoreRecoveryInput.previousCoreEndZoneOffsetSeconds].
 */
private fun coreOf(
    session: SleepSessionEntity,
    historical: List<SleepSessionEntity>,
): CoreRecoveryInput =
    CoreRecoveryInput.fromSingleSession(
        sessionId = session.id,
        startTimeMs = session.startTime,
        endTimeMs = session.endTime,
        coreSleepDurationMinutes = session.durationMinutes,
        endZoneOffsetSeconds = session.endZoneOffsetSeconds,
        previousCoreEndZoneOffsetSeconds = historical.maxByOrNull { it.endTime }?.endZoneOffsetSeconds,
    )

class HrCoverageValidatorTest {
    private val validator = HrCoverageValidator()

    @Test
    fun `isValid_coverageAbove70pct_returnsTrue`() {
        val sessionStart = 1000L
        val sessionEnd = 10000L
        val records =
            listOf(
                mockHeartRateRecord(timestampMs = 2000L),
                mockHeartRateRecord(timestampMs = 8000L),
            )

        val result = validator.isValid(sessionStart, sessionEnd, records)

        assertTrue(result)
    }

    @Test
    fun `isValid_coverageBelow70pct_returnsFalse`() {
        val sessionStart = 1000L
        val sessionEnd = 100000L
        val records =
            listOf(
                mockHeartRateRecord(timestampMs = 2000L),
            )

        val result = validator.isValid(sessionStart, sessionEnd, records)

        assertFalse(result)
    }
}

private fun mockSession(
    id: String = "1",
    startTime: Long = 1000L,
    endTime: Long = 10000L,
    durationMinutes: Int = 150,
    endZoneOffsetSeconds: Int? = 0,
): SleepSessionEntity =
    SleepSessionEntity(
        id = id,
        startTime = startTime,
        endTime = endTime,
        durationMinutes = durationMinutes,
        deepSleepMinutes = 90,
        remSleepMinutes = 30,
        lightSleepMinutes = 20,
        awakeMinutes = 10,
        efficiency = 0.9f,
        endZoneOffsetSeconds = endZoneOffsetSeconds,
    )

private fun mockHeartRateRecord(
    timestampMs: Long = 1000L,
    bpm: Int = 60,
    sessionId: String? = null,
): HeartRateRecordEntity =
    HeartRateRecordEntity(
        id = "hr_$timestampMs",
        beatsPerMinute = bpm,
        timestampMs = timestampMs,
        recordType = "SLEEP",
        sessionId = sessionId,
    )
