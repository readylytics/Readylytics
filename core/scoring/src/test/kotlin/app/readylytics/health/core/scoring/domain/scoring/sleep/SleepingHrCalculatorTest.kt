package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.model.SleepHrSample
import io.mockk.coEvery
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
}
