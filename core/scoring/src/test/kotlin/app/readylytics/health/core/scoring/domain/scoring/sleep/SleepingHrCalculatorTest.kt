package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.model.domain.model.SleepHrSample
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepingHrCalculatorTest {
    private val repository = mockk<ScoringHistoryRepository>()
    private val calculator = SleepingHrCalculator(repository)

    private fun stubSamples(vararg bpm: Int) {
        coEvery { repository.getSleepHrProjectionForSessions(any()) } returns bpm.map { SleepHrSample("night", it) }
        coEvery { repository.getSleepHrSamplesForSession(any()) } returns bpm.sorted()
    }

    @Test
    fun `picks the configured low percentile of the unsorted samples`() =
        runTest {
            stubSamples(59, 50, 58, 51, 57, 52, 56, 53, 55, 54)

            assertEquals(50, calculator.calculate(setOf("night"), percentile = 5))
            assertEquals(51, calculator.calculate(setOf("night"), percentile = 12))
            assertEquals(51, calculator.calculate(setOf("night"), percentile = 15))
        }

    @Test
    fun `reads all segments of the core sleep`() =
        runTest {
            coEvery { repository.getSleepHrProjectionForSessions(match { it.toSet() == setOf("a", "b") }) } returns
                (60..69).map { SleepHrSample("a", it) } + (50..59).map { SleepHrSample("b", it) }

            assertEquals(51, calculator.calculate(setOf("a", "b"), percentile = 5))
        }

    @Test
    fun `is null without samples`() =
        runTest {
            stubSamples()

            assertNull(calculator.calculate(setOf("night"), percentile = 5))
        }

    @Test
    fun `with a night cache matches the uncached value and reads each night once`() =
        runTest {
            val bpmByNight =
                mapOf(
                    "core-1" to listOf(48, 52, 61),
                    "core-2" to listOf(47, 55),
                    "outside" to listOf(43, 49),
                )
            coEvery { repository.getSleepHrProjectionForSessions(any()) } answers {
                firstArg<List<String>>().flatMap { id -> bpmByNight.getValue(id).map { SleepHrSample(id, it) } }
            }
            coEvery { repository.getAvgSleepHrForSessions(any()) } returns emptyMap()
            coEvery { repository.getSleepRmssdForSessionsMap(any()) } returns emptyMap()
            val sessions =
                listOf("core-1", "core-2").map { id ->
                    mockk<SleepSession> { every { this@mockk.id } returns id }
                }
            val cache = WalkForwardBaselineContext(sessions, repository)
            val coreIds = setOf("core-1", "core-2")

            suspend fun calculate(
                ids: Set<String>,
                context: WalkForwardBaselineContext?,
            ) = calculator.calculate(ids, percentile = 15, context, sourceGen = 7L, snapshotId = "snapshot")

            val uncached = calculate(coreIds, context = null)
            assertEquals(48, uncached)
            assertEquals(uncached, calculate(coreIds, cache))
            assertEquals(uncached, calculate(coreIds, cache))
            // A night the run did not preload is still read, not dropped.
            assertEquals(calculate(coreIds + "outside", context = null), calculate(coreIds + "outside", cache))

            coVerify(exactly = 2) { repository.getSleepHrProjectionForSessions(listOf("core-1", "core-2")) }
        }
}
