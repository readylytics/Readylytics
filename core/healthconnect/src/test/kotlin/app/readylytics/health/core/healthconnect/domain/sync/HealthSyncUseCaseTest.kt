package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.*
import app.readylytics.health.core.model.domain.model.Result
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HealthSyncUseCaseTest {
    private val dailySyncUseCase = mockk<DailySyncUseCase>(relaxed = true)
    private val resyncRangeUseCase = mockk<ResyncRangeUseCase>(relaxed = true)
    private val coordinator =
        object : HealthMutationCoordinator {
            override suspend fun <T> withMutation(block: suspend () -> T): T = block()

            override suspend fun <T> withMaintenance(operationId: String, block: suspend () -> T): T = block()
        }

    private val useCase = HealthSyncUseCase(
        dailySyncUseCase = dailySyncUseCase,
        resyncRangeUseCase = resyncRangeUseCase,
        coordinator = coordinator,
    )

    @Test
    fun sync_delegatesToDailySyncUseCaseWithRequestedWindow() = runTest {
        coEvery { dailySyncUseCase.run(any(), any()) } returns Result.success(Unit)

        useCase.sync(windowDays = 3)

        coVerify { dailySyncUseCase.run(3, null) }
    }

    @Test
    fun resyncRange_delegatesToResyncRangeUseCaseWithRequestedRange() = runTest {
        val startDate = LocalDate.of(2024, 6, 1)
        val endDate = LocalDate.of(2024, 6, 2)
        coEvery { resyncRangeUseCase.run(any(), any(), any(), any()) } returns Result.success(Unit)

        useCase.resyncRange(startDate, endDate)

        coVerify { resyncRangeUseCase.run(startDate, endDate, 30, null) }
    }

    @Test
    fun recomputeRange_delegatesToResyncRangeUseCaseWithSkipIngestAndPrune() = runTest {
        // SCORE-007: recomputeRange must skip Health Connect re-ingestion entirely.
        val startDate = LocalDate.of(2024, 6, 1)
        val endDate = LocalDate.of(2024, 6, 2)
        coEvery {
            resyncRangeUseCase.run(any(), any(), any(), any(), skipIngestAndPrune = true)
        } returns Result.success(Unit)

        useCase.recomputeRange(startDate, endDate)

        coVerify {
            resyncRangeUseCase.run(startDate, endDate, 30, null, skipIngestAndPrune = true)
        }
    }

    @Test
    fun sync_returnsResultProducedByDailySyncUseCase() = runTest {
        coEvery { dailySyncUseCase.run(any(), any()) } returns Result.failure("nope", "SYNC_ERROR")

        val result = useCase.sync(windowDays = 3)

        assertTrue(result is Result.Failure)
        assertEquals("SYNC_ERROR", result.code)
    }

}
