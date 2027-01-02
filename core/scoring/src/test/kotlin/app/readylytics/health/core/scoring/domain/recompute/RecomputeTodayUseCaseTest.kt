package app.readylytics.health.core.scoring.domain.recompute

import app.readylytics.health.core.model.domain.sync.ScoreInvalidation.AffectedRange
import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.workers.WorkerScheduler
import io.mockk.coEvery
import io.mockk.coVerify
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
    private val scheduler = mockk<WorkerScheduler>(relaxed = true)
    private val day = LocalDate.of(2026, 9, 26)
    private val useCase = RecomputeTodayUseCase(coordinator, scoring, scheduler)

    @Test
    fun recomputeRunsInsideTheMutationLock() = runTest {
        var lockedWhileScoring = false
        coEvery { scoring.computeAndPersistDailySummary(day) } coAnswers { lockedWhileScoring = coordinator.locked }
        assertTrue(useCase.execute(day).isSuccess)
        assertTrue(lockedWhileScoring)
    }

    @Test
    fun maintenanceSchedulesExactlyOneBoundedDayWithoutScoring() = runTest {
        coordinator.maintenancePending = true
        val result = useCase.execute(day)
        assertEquals("MAINTENANCE_PENDING", (result as Result.Failure).code)
        coVerify(exactly = 1) {
            scheduler.scheduleResyncWorker(
                true,
                RecomputeScope.Range(AffectedRange(day, day)),
                RecalcTrigger.SETTINGS_CHANGE,
                null,
            )
        }
        coVerify(exactly = 0) { scoring.computeAndPersistDailySummary(any()) }
    }

    @Test
    fun cancellationPropagatesWithoutScheduling() = runTest {
        coEvery { scoring.computeAndPersistDailySummary(day) } throws CancellationException("cancel")
        assertFailsWith<CancellationException> { useCase.execute(day) }
        coVerify(exactly = 0) { scheduler.scheduleResyncWorker(any(), any(), any(), any()) }
    }

    @Test
    fun scoringFailureReturnsStableFailure() = runTest {
        coEvery { scoring.computeAndPersistDailySummary(day) } throws IllegalStateException("bad score")
        assertEquals("RECOMPUTE_TODAY_ERROR", (useCase.execute(day) as Result.Failure).code)
        coVerify(exactly = 0) { scheduler.scheduleResyncWorker(any(), any(), any(), any()) }
    }

    @Test
    fun fallbackSchedulingFailureReturnsStableFailure() = runTest {
        coordinator.maintenancePending = true
        coEvery {
            scheduler.scheduleResyncWorker(any(), any(), any(), any())
        } throws IllegalStateException("enqueue")
        assertEquals("RECOMPUTE_TODAY_ERROR", (useCase.execute(day) as Result.Failure).code)
    }

    private class FakeCoordinator : HealthMutationCoordinator {
        var maintenancePending = false
        var locked = false
            private set

        override suspend fun <T> withMutation(block: suspend () -> T): T {
            check(!maintenancePending) { "MAINTENANCE_PENDING" }
            locked = true
            return try {
                block()
            } finally {
                locked = false
            }
        }

        override suspend fun <T> withMaintenance(
            operationId: String,
            block: suspend () -> T,
        ): T = error("Not used by RecomputeTodayUseCase")
    }
}
