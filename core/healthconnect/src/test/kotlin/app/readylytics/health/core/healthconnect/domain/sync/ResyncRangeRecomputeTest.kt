package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.*
import app.readylytics.health.core.model.domain.repository.WalkForwardFatigueContext
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** What one failing day, or a whole failing chunk, does to a historical recompute. */
class ResyncRangeRecomputeTest : ResyncRangeUseCaseTestBase() {
    @Test
    fun `recompute opens one transaction per day`() =
        runTest {
            // 65 days => 65 per-day transactions: bounded so a kill or failure leaves previously
            // calculated days committed and avoids holding the database writer lock for 30 days.
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64)

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            assertEquals(65, transactionRunner.transactionCount)
            assertEquals(1, transactionRunner.maxDepth)
        }

    @Test
    fun `recompute checkpoints only after a chunk transaction commits`() =
        runTest {
            // A checkpoint saved inside the transaction would record days as done that a rollback
            // then discarded, so a resumed run would skip them.
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64)
            val depthAtCheckpoint = mutableListOf<Int>()
            checkpointStore.onSave = { depthAtCheckpoint += transactionRunner.openDepth }

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            assertTrue(depthAtCheckpoint.all { it == 0 })
        }

    @Test
    fun `a failing day is journaled and every other day is still scored`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64)
            val failingDay = startDate.plusDays(34)
            coEvery {
                scoringRepository.computeAndPersistDailySummary(
                    failingDay,
                    any(),
                    any(),
                    any(),
                    any(),
                )
            } throws IllegalStateException("scoring failed")

            val result =
                useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            assertTrue(result.isSuccess)
            assertEquals(65, transactionRunner.transactionCount)
            coVerify(exactly = 1) { dirtyRangeStore.journalDirtyRange(any(), any(), any(), any()) }
            coVerify(exactly = 1) { dirtyRangeStore.journalDirtyRange(failingDay, endDate, "FAILED_DAY", any()) }
        }

    @Test
    fun `a chunk in which every day fails ends the run at the prior checkpoint`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64)
            coEvery {
                scoringRepository.computeAndPersistDailySummary(
                    match { !it.isBefore(startDate.plusDays(30)) },
                    any(),
                    any(),
                    any(),
                    any(),
                )
            } throws IllegalStateException("database unavailable")

            val result =
                useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            assertEquals(false, result.isSuccess)
            assertEquals(60, transactionRunner.transactionCount)
            assertEquals(ResyncPhase.RECOMPUTE, checkpointStore.value?.phase)
            assertEquals(startDate.plusDays(30), checkpointStore.value?.nextDate)
            coVerify(exactly = 0) { changeSynchronizer.commitTokens(any(), any()) }
        }

    @Test
    fun `resyncRange fetches and supplies WalkForwardFatigueContext for each recompute chunk`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64) // 3 chunks: 30, 30, 5

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            coVerify(exactly = 1) {
                scoringRepository.fetchWalkForwardFatigueContext(any(), any(), any(), any())
            }
            coVerify(exactly = 65) {
                scoringRepository.computeAndPersistDailySummary(any(), any(), any(), any(), any())
            }
        }
}
