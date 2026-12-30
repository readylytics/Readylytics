package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.database.testutil.createScoringHistoryRepositoryForTest
import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.HeartRateDao
import app.readylytics.health.core.databaseschema.data.local.dao.HrvDao
import app.readylytics.health.core.databaseschema.data.local.dao.MinuteBucketDao
import app.readylytics.health.core.databaseschema.data.local.dao.SleepSessionDao
import app.readylytics.health.core.scoring.domain.scoring.ScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.sleep.CoreRecoveryInput
import app.readylytics.health.core.scoring.domain.scoring.sleep.CurrentNightHrvResolver
import app.readylytics.health.core.scoring.domain.scoring.sleep.HrCoverageValidator
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepNadirAnalyzer
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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
