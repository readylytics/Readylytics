package app.readylytics.health.core.scoring.domain.recompute

import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RecomputeTodayUseCaseTest {
    private val coordinator = FakeCoordinator()
    private val scoring = mockk<ScoringRepository>(relaxed = true)
    private val day = LocalDate.of(2026, 9, 26)
    private val useCase = RecomputeTodayUseCase(coordinator, scoring)

    @Test
    fun recomputeRunsInsideTheMutationLock() = runTest {
        var lockedWhileScoring = false
        coEvery { scoring.computeAndPersistDailySummary(day) } coAnswers { lockedWhileScoring = coordinator.locked }
        assertTrue(useCase.execute(day).isSuccess)
        assertTrue(lockedWhileScoring)
    }

    @Test
    fun cancellationPropagates() = runTest {
        coEvery { scoring.computeAndPersistDailySummary(day) } throws CancellationException("cancel")
        assertFailsWith<CancellationException> { useCase.execute(day) }
    }

    @Test
    fun scoringFailureReturnsStableFailure() = runTest {
        coEvery { scoring.computeAndPersistDailySummary(day) } throws IllegalStateException("bad score")
        assertEquals("RECOMPUTE_TODAY_ERROR", (useCase.execute(day) as Result.Failure).code)
    }

    private class FakeCoordinator : HealthMutationCoordinator {
        var locked = false
            private set

        override suspend fun <T> withMutation(block: suspend () -> T): T {
            locked = true
            return try {
                block()
            } finally {
                locked = false
            }
        }
    }
}
