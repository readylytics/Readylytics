package app.readylytics.health.feature.vitals.usecase

import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.repository.DailyMetricsRepository
import app.readylytics.health.core.model.domain.repository.DailySummaryRepository
import app.readylytics.health.core.model.domain.service.BodyTemperatureBaselineProvider
import app.readylytics.health.core.testing.FakeUserPreferencesReader
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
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
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveVitalsOverviewUseCaseTest {
    private val summaryRepository = mockk<DailySummaryRepository>()
    private val metricsRepository = mockk<DailyMetricsRepository>()
    private val baselineProvider = mockk<BodyTemperatureBaselineProvider>()
    private val settings = FakeUserPreferencesReader()

    // Already 12 June in Kiritimati (UTC+14), still 11 June in UTC.
    private val clock = Clock.fixed(Instant.parse("2026-06-11T12:00:00Z"), ZoneOffset.UTC)
    private val zone = ZoneId.of("Pacific/Kiritimati")
    private val today = LocalDate.of(2026, 6, 12)

    private fun TestScope.useCase() =
        ObserveVitalsOverviewUseCase(
            dailySummaryRepository = summaryRepository,
            dailyMetricsRepository = metricsRepository,
            bodyTemperatureBaselineProvider = baselineProvider,
            settingsRepo = settings,
            clock = clock,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

    private fun startOf(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun `vitals range uses the persisted scoring timezone`() {
        val selectedDate = LocalDate.of(2026, 6, 10)
        val scoringZone = ZoneId.of("Pacific/Kiritimati")

        val result = resolveVitalsRangeWindow(7, selectedDate, scoringZone, today)

        assertEquals(
            selectedDate
                .minusDays(6)
                .atStartOfDay(scoringZone)
                .toInstant()
                .toEpochMilli(),
            result.fromMs,
        )
        assertEquals(selectedDate.minusDays(6), result.startDate)
        assertEquals(selectedDate.atStartOfDay(scoringZone).toInstant().toEpochMilli(), result.selectedMidnightMs)
    }

    @Test
    fun `history of a past day observes that day and its range`() =
        runTest {
            val day = LocalDate.of(2026, 6, 10)
            val latest = DailySummary(date = day)
            val range = listOf(latest, DailySummary(date = day.minusDays(1)))
            every { summaryRepository.observeByDate(startOf(day)) } returns flowOf(latest)
            every { summaryRepository.observeSince(startOf(day.minusDays(6))) } returns flowOf(range)

            val history = useCase().history(day, rangeDays = 7, scoringZone = zone).first()

            assertEquals(latest, history.latestSummary)
            assertEquals(range, history.summaries)
            verify(exactly = 0) { summaryRepository.observeSince(startOf(day)) }
        }

    @Test
    fun `history of today in the scoring zone follows today's summary`() =
        runTest {
            val summary = DailySummary(date = today)
            every { summaryRepository.observeSince(any()) } returns flowOf(emptyList())
            every { summaryRepository.observeSince(startOf(today)) } returns flowOf(listOf(summary))

            val history = useCase().history(today, rangeDays = 7, scoringZone = zone).first()

            assertEquals(summary, history.latestSummary)
            verify(exactly = 0) { summaryRepository.observeByDate(any()) }
        }

    @Test
    fun `preferences that no chart uses do not emit again`() =
        runTest {
            val seen = mutableListOf<VitalsChartPreferences>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                useCase().chartPreferences().toList(seen)
            }
            settings.update { it.copy(goalSleepHours = it.goalSleepHours + 1f) }
            runCurrent()
            assertEquals(1, seen.size)

            settings.update { it.copy(hrvWarningThreshold = it.hrvWarningThreshold - 0.05f) }
            runCurrent()
            assertEquals(2, seen.size)
        }

    @Test
    fun `a day change drops the previous day's values before the new ones arrive`() =
        runTest {
            val first = LocalDate.of(2026, 6, 10)
            val second = first.plusDays(1)
            val metrics = DailyMetrics(date = first, nocturnalHrvRounded = 42)
            every { metricsRepository.observeByDate(first) } returns flowOf(metrics)
            every { metricsRepository.observeByDate(second) } returns MutableSharedFlow()
            every { baselineProvider.observeBaseline(first) } returns flowOf(36.5f)
            every { baselineProvider.observeBaseline(second) } returns MutableSharedFlow()
            val selectedDate = MutableStateFlow(first)
            val seen = mutableListOf<VitalsDayInputs>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                useCase().dayInputs(selectedDate).toList(seen)
            }
            runCurrent()
            assertEquals(metrics, seen.last().metrics.valueFor(first))
            assertEquals(36.5f, seen.last().bodyTemperatureBaseline.valueFor(first))
            assertNull(seen.last().metrics.valueFor(second))

            selectedDate.value = second
            runCurrent()

            assertEquals(Dated<DailyMetrics>(second, null), seen.last().metrics)
            assertEquals(Dated<Float>(second, null), seen.last().bodyTemperatureBaseline)
        }
}
