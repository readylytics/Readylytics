package app.readylytics.health.core.database.data.repository

import app.readylytics.health.core.model.domain.date.ScoringZoneClock
import app.readylytics.health.core.databaseschema.data.local.dao.BloodPressureRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.HeartRateDao
import app.readylytics.health.core.databaseschema.data.local.dao.HrvDao
import app.readylytics.health.core.databaseschema.data.local.dao.OxygenSaturationRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.SleepSessionDao
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SelectedDateRepositoryTest {
    private lateinit var repository: SelectedDateRepository
    private val dao: DailySummaryDao =
        mockk {
            every { observeEarliestDateMs() } returns flowOf(null)
        }
    private val testScope = CoroutineScope(UnconfinedTestDispatcher())
    private val testClock: Clock = Clock.fixed(Instant.parse("2026-08-27T00:00:00Z"), ZoneOffset.UTC)
    private val today: LocalDate = LocalDate.now(testClock)

    /** Only the daily summaries hold data. */
    private fun createRepository(
        dao: DailySummaryDao,
        clock: ScoringZoneClock,
    ) = SelectedDateRepository(
        dao = dao,
        sleepSessionDao = mockk { every { observeEarliestSessionTime() } returns flowOf(null) },
        heartRateDao = mockk { every { observeEarliestHrTime() } returns flowOf(null) },
        hrvDao = mockk { every { observeEarliestHrvTime() } returns flowOf(null) },
        oxygenSaturationRecordDao = mockk { every { observeEarliestSpo2Time() } returns flowOf(null) },
        bloodPressureRecordDao = mockk { every { observeEarliestBpTime() } returns flowOf(null) },
        appScope = testScope,
        clock = clock,
    )

    @Before
    fun setUp() {
        repository = createRepository(dao, ScoringZoneClock(testClock))
    }

    @Test
    fun `selectedDate tracks current date using injected clock`() =
        runTest {
            assertEquals(LocalDate.of(2026, 8, 27), repository.selectedDate.value)
        }

    @Test
    fun `resetToToday sets date to current date`() =
        runTest {
            repository.resetToToday()
            assertEquals(today, repository.selectedDate.value)
        }

    @Test
    fun `advanceTodayIfNeeded does nothing when already on today and day unchanged`() =
        runTest {
            repository.advanceTodayIfNeeded()
            assertEquals(today, repository.selectedDate.value)
        }

    @Test
    fun `advanceTodayIfNeeded leaves explicit past-date selection alone when day unchanged`() =
        runTest {
            val pastDate = today.minusDays(3)
            repository.updateSelectedDate(pastDate)

            repository.advanceTodayIfNeeded()

            assertEquals(pastDate, repository.selectedDate.value)
        }

    @Test
    fun `advanceTodayIfNeeded leaves explicit past-date selection alone across repeated foreground events`() =
        runTest {
            val pastDate = today.minusDays(2)
            repository.updateSelectedDate(pastDate)

            repeat(5) { repository.advanceTodayIfNeeded() }

            assertEquals(pastDate, repository.selectedDate.value)
        }

    @Test
    fun `updateSelectedDate prevents future dates`() =
        runTest {
            val futureDate = today.plusDays(10)
            repository.updateSelectedDate(futureDate)
            assertEquals(today, repository.selectedDate.value)
        }

    @Test
    fun `updateSelectedDate allows past dates`() =
        runTest {
            val pastDate = today.minusDays(5)
            repository.updateSelectedDate(pastDate)
            assertEquals(pastDate, repository.selectedDate.value)
        }

    @Test
    fun `selectNextDay increments date when not today`() =
        runTest {
            val pastDate = today.minusDays(5)
            repository.updateSelectedDate(pastDate)
            repository.selectNextDay()
            assertEquals(pastDate.plusDays(1), repository.selectedDate.value)
        }

    @Test
    fun `selectNextDay does nothing when date is today`() =
        runTest {
            repository.updateSelectedDate(today)
            repository.selectNextDay()
            assertEquals(today, repository.selectedDate.value)
        }

    @Test
    fun `selectPreviousDay decrements date`() =
        runTest {
            val date = today.minusDays(3)
            repository.updateSelectedDate(date)
            repository.selectPreviousDay()
            assertEquals(date.minusDays(1), repository.selectedDate.value)
        }

    @Test
    fun `concurrent resetToToday calls maintain consistency`() =
        runTest {
            val jobs =
                (1..100).map {
                    launch {
                        repository.resetToToday()
                    }
                }
            jobs.forEach { it.join() }
            assertEquals(today, repository.selectedDate.value)
        }

    @Test
    fun `concurrent date operations maintain valid state`() =
        runTest {
            val pastDate = today.minusDays(10)
            repository.updateSelectedDate(pastDate)

            val jobs =
                (1..50).map { i ->
                    launch {
                        when (i % 3) {
                            0 -> repository.selectNextDay()
                            1 -> repository.selectPreviousDay()
                            else -> repository.resetToToday()
                        }
                    }
                }
            jobs.forEach { it.join() }

            val finalDate = repository.selectedDate.value
            assert(finalDate <= today) { "Final date should not be in future" }
        }

    @Test
    fun `concurrent updateSelectedDate and resetToToday race handling`() =
        runTest {
            val jobs =
                (1..50).map { i ->
                    launch {
                        if (i % 2 == 0) {
                            repository.resetToToday()
                        } else {
                            repository.updateSelectedDate(today.minusDays(1))
                        }
                    }
                }
            jobs.forEach { it.join() }

            val finalDate = repository.selectedDate.value
            assert(
                finalDate == today || finalDate == today.minusDays(1),
            ) {
                "Final date should be either today or yesterday"
            }
        }

    // --- earliestDate boundary tests ---

    private fun repositoryWithEarliestDate(earliest: LocalDate): SelectedDateRepository {
        val epochMs =
            earliest
                .atStartOfDay(testClock.zone)
                .toInstant()
                .toEpochMilli()
        val daoWithEarliest: DailySummaryDao =
            mockk {
                every { observeEarliestDateMs() } returns flowOf(epochMs)
            }
        return createRepository(daoWithEarliest, ScoringZoneClock(testClock))
    }

    @Test
    fun `selectPreviousDay does nothing when at earliest date`() =
        runTest {
            val earliest = today.minusDays(5)
            val repo = repositoryWithEarliestDate(earliest)
            repo.updateSelectedDate(earliest)

            repo.selectPreviousDay()
            assertEquals(earliest, repo.selectedDate.value)
        }

    @Test
    fun `selectPreviousDay works when above earliest date`() =
        runTest {
            val earliest = today.minusDays(10)
            val repo = repositoryWithEarliestDate(earliest)
            val startDate = earliest.plusDays(2)
            repo.updateSelectedDate(startDate)

            repo.selectPreviousDay()
            assertEquals(startDate.minusDays(1), repo.selectedDate.value)
        }

    @Test
    fun `updateSelectedDate clamps to earliest date`() =
        runTest {
            val earliest = today.minusDays(5)
            val repo = repositoryWithEarliestDate(earliest)

            repo.updateSelectedDate(earliest.minusDays(3))
            assertEquals(earliest, repo.selectedDate.value)
        }

    @Test
    fun `earliestDate combines all DAOs minimum times`() =
        runTest {
            val date1 = today.minusDays(10)
            val date2 = today.minusDays(15)
            val date3 = today.minusDays(5)

            val ms1 = date1.atStartOfDay(testClock.zone).toInstant().toEpochMilli()
            val ms2 = date2.atStartOfDay(testClock.zone).toInstant().toEpochMilli()
            val ms3 = date3.atStartOfDay(testClock.zone).toInstant().toEpochMilli()

            val mockDailySummaryDao: DailySummaryDao =
                mockk {
                    every { observeEarliestDateMs() } returns flowOf(ms1)
                }
            val mockSleepDao: SleepSessionDao =
                mockk {
                    every { observeEarliestSessionTime() } returns flowOf(ms2)
                }
            val mockHrDao: HeartRateDao =
                mockk {
                    every { observeEarliestHrTime() } returns flowOf(ms3)
                }
            val mockHrvDao: HrvDao =
                mockk {
                    every { observeEarliestHrvTime() } returns flowOf(null)
                }
            val mockSpo2Dao: OxygenSaturationRecordDao =
                mockk {
                    every { observeEarliestSpo2Time() } returns flowOf(null)
                }
            val mockBpDao: BloodPressureRecordDao =
                mockk {
                    every { observeEarliestBpTime() } returns flowOf(null)
                }

            val repo =
                SelectedDateRepository(
                    dao = mockDailySummaryDao,
                    sleepSessionDao = mockSleepDao,
                    heartRateDao = mockHrDao,
                    hrvDao = mockHrvDao,
                    oxygenSaturationRecordDao = mockSpo2Dao,
                    bloodPressureRecordDao = mockBpDao,
                    appScope = testScope,
                    clock = ScoringZoneClock(testClock),
                )

            assertEquals(date2, repo.earliestDate.value)
        }

    @Test
    fun `selectedDate is coerced to earliestDate when earliestDate shifts forward`() =
        runTest {
            val dateBefore = today.minusDays(15)
            val dateAfter = today.minusDays(5)

            val msBefore = dateBefore.atStartOfDay(testClock.zone).toInstant().toEpochMilli()
            val msAfter = dateAfter.atStartOfDay(testClock.zone).toInstant().toEpochMilli()

            val earliestFlow = MutableStateFlow<Long?>(msBefore)

            val mockDailySummaryDao: DailySummaryDao =
                mockk {
                    every { observeEarliestDateMs() } returns earliestFlow
                }

            val repo =
                createRepository(mockDailySummaryDao, ScoringZoneClock(testClock))

            repo.updateSelectedDate(dateBefore)
            assertEquals(dateBefore, repo.selectedDate.value)

            earliestFlow.value = msAfter

            assertEquals(dateAfter, repo.selectedDate.value)
        }

    @Test
    fun `reading the saved zone corrects a passively selected today`() =
        runTest {
            val clock = ScoringZoneClock(testClock)
            val repository = createRepository(dao, clock)

            clock.useZone(ZoneId.of("America/New_York"))
            assertEquals(today.minusDays(1), repository.selectedDate.value)

            clock.useZone(ZoneOffset.UTC)
            assertEquals(today, repository.selectedDate.value)
        }

    @Test
    fun `a zone change keeps an explicitly selected day`() =
        runTest {
            val clock = ScoringZoneClock(testClock)
            val repository = createRepository(dao, clock)
            repository.updateSelectedDate(today.minusDays(5))

            clock.useZone(ZoneId.of("America/New_York"))

            assertEquals(today.minusDays(5), repository.selectedDate.value)
        }
}
