package app.readylytics.health.feature.sleep.usecase

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.repository.DailyMetricsRepository
import app.readylytics.health.core.model.domain.repository.DailySummaryRepository
import app.readylytics.health.core.model.domain.repository.HeartRateRepository
import app.readylytics.health.core.model.domain.repository.HeartRateResolution
import app.readylytics.health.core.model.domain.repository.HeartRateSeries
import app.readylytics.health.core.model.domain.repository.HrvRecordData
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.repository.SleepSessionRepository
import app.readylytics.health.feature.sleep.buildCoreSleepSession
import app.readylytics.health.feature.sleep.buildDailyMetrics
import app.readylytics.health.feature.sleep.buildDailySummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveSleepDayUseCaseTest {
    private val summaryRepository = mockk<DailySummaryRepository>()
    private val metricsRepository = mockk<DailyMetricsRepository>()
    private val sessionRepository = mockk<SleepSessionRepository>()
    private val heartRateRepository = mockk<HeartRateRepository>()

    // Already 12 June in Kiritimati (UTC+14), still 11 June in UTC.
    private val clock = Clock.fixed(Instant.parse("2026-06-11T12:00:00Z"), ZoneOffset.UTC)
    private val scoringZone = ZoneId.of("Pacific/Kiritimati")
    private val today = LocalDate.of(2026, 6, 12)
    private val session = buildCoreSleepSession(today, scoringZone)

    @Before
    fun setUp() {
        every { summaryRepository.observeSince(any()) } returns flowOf(emptyList())
        every { summaryRepository.observeByDate(any()) } returns flowOf(null)
        coEvery { summaryRepository.getByDate(any()) } returns null
        every { metricsRepository.observeByDate(any()) } returns flowOf(null)
        every { sessionRepository.observeSince(any()) } returns flowOf(emptyList())
        every { sessionRepository.observeFirstSessionEndingInRange(any(), any()) } returns flowOf(null)
        every { sessionRepository.observeSessionStages(any()) } returns flowOf(emptyList())
        every { heartRateRepository.observeSleepHrTimelineForSession(any()) } returns
            flowOf(HeartRateSeries(emptyList(), HeartRateResolution.RECONSTRUCTED))
        every { heartRateRepository.observeSleepHrvTimelineForSession(any()) } returns flowOf(emptyList())
    }

    private fun TestScope.observe(date: LocalDate) =
        ObserveSleepDayUseCase(
            dailySummaryRepository = summaryRepository,
            dailyMetricsRepository = metricsRepository,
            sleepSessionRepository = sessionRepository,
            heartRateRepository = heartRateRepository,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )(SleepDayRequest(date = date, trendDayCount = 7, prefs = prefs))

    private val prefs =
        SleepScoringPrefs(
            scoringZoneId = scoringZone,
            coreMergeGapMinutes = 60,
            supplementalCutoffMinutesOfDay = 18 * 60,
            minimumCountedSleepSegmentMinutes = 20,
            supplementalArchitectureCoveragePercent = 80,
            goalSleepHours = 8f,
        )

    private fun startOf(day: LocalDate) = day.atStartOfDay(scoringZone).toInstant().toEpochMilli()

    @Test
    fun `today in the scoring zone follows changes to the summary`() =
        runTest {
            val stored = MutableStateFlow<List<DailySummary>>(emptyList())
            every { summaryRepository.observeSince(startOf(today)) } returns stored
            val seen = mutableListOf<SleepDay>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { observe(today).toList(seen) }
            runCurrent()
            assertNull(seen.last().summary)

            val updated = buildDailySummary(today, sleepDurationMinutes = 300)
            stored.value = listOf(updated)
            runCurrent()

            assertEquals(updated, seen.last().summary)
            coVerify(exactly = 0) { summaryRepository.getByDate(any()) }
        }

    @Test
    fun `a past day reads its summary once`() =
        runTest {
            val yesterday = today.minusDays(1)
            val summary = buildDailySummary(yesterday)
            coEvery { summaryRepository.getByDate(startOf(yesterday)) } returns summary

            assertEquals(summary, observe(yesterday).first().summary)

            coVerify(exactly = 1) { summaryRepository.getByDate(startOf(yesterday)) }
            // Only the history of the card charts is observed, never the past day's own summary.
            verify(exactly = 0) { summaryRepository.observeSince(startOf(yesterday)) }
        }

    @Test
    fun `recent summaries reach back over the charted days and metrics match the selected day`() =
        runTest {
            val previous = buildDailySummary(today.minusDays(1), sleepScore = 71f)
            val metrics = buildDailyMetrics(today)
            every { summaryRepository.observeSince(startOf(today.minusDays(6))) } returns flowOf(listOf(previous))
            every { metricsRepository.observeByDate(today) } returns flowOf(metrics)

            val day = observe(today).first()

            assertEquals(listOf(previous), day.recentSummaries)
            assertEquals(metrics, day.metrics)
        }

    @Test
    fun `a day without a session has an empty night and reads no samples`() =
        runTest {
            val night = observe(today).first().night

            assertEquals(
                SleepNight(null, emptyList(), HeartRateSeries(emptyList(), HeartRateResolution.RAW), emptyList()),
                night,
            )
            verify(exactly = 0) { heartRateRepository.observeSleepHrTimelineForSession(any()) }
            verify(exactly = 0) { heartRateRepository.observeSleepHrvTimelineForSession(any()) }
        }

    @Test
    fun `the night belongs to the session that ended within the scoring day`() =
        runTest {
            val hrv = listOf(mockk<HrvRecordData>())
            every {
                sessionRepository.observeFirstSessionEndingInRange(startOf(today), startOf(today.plusDays(1)))
            } returns flowOf(session)
            every { heartRateRepository.observeSleepHrvTimelineForSession(session.id) } returns flowOf(hrv)

            val night = observe(today).first { it.night.hrvSamples.isNotEmpty() }.night

            assertEquals(session, night.session)
            assertEquals(hrv, night.hrvSamples)
            assertEquals(HeartRateResolution.RECONSTRUCTED, night.heartRate.resolution)
        }

    @Test
    fun `the trend covers each requested day and queries two days further back`() =
        runTest {
            val queryStart = startOf(today.minusDays(8))
            every { sessionRepository.observeSince(queryStart) } returns flowOf(listOf<SleepSessionData>(session))

            val trend = observe(today).first().trendDays

            assertEquals((6L downTo 0L).map(today::minusDays), trend.map { it.scoreDay })
            assertEquals(480, trend.last().totalDurationMinutes)
            assertTrue(trend.dropLast(1).all { it.totalDurationMinutes == null })
        }
}
