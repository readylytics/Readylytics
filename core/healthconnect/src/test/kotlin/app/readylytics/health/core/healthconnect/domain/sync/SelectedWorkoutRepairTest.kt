package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation.AffectedRange
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals

class SelectedWorkoutRepairTest : HistoricalRecomputeOrchestratorTestBase() {
    private val today = LocalDate.of(2026, 9, 15)
    private val repair = HistoricalRecomputeRequest.SelectedWorkoutRepair
    private val watchSelected =
        UserPreferences(
            deviceByDataType = mapOf(HealthDataType.EXERCISE.name to "Watch"),
            retentionDaysEnabled = true,
            retentionDays = 30,
            scoringZoneId = "UTC",
        )

    @Test
    fun `without a selected device nothing is pruned and the repair is marked done`() =
        runTest {
            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator().run(repair, noProgress))

            coVerify(exactly = 1) { settings.updateSelectedWorkoutRepairCompleted(true) }
            coVerify(exactly = 0) { resync.execute(any(), any(), any(), any()) }
            verifyPrunes(0)
        }

    @Test
    fun `a completed repair does nothing`() =
        runTest {
            givenPreferences(watchSelected.copy(selectedWorkoutRepairCompleted = true))

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator().run(repair, noProgress))

            coVerify(exactly = 0) { settings.updateSelectedWorkoutRepairCompleted(any()) }
            verifyPrunes(0)
        }

    @Test
    fun `the recomputed range comes from the journaled tickets, not from the prune result`() =
        runTest {
            givenPreferences(watchSelected)
            coEvery { pruner.pruneExcludedWorkouts(any(), any(), any(), any()) } returns null
            val day = today.minusDays(4)

            orchestrator(pendingBatches(listOf(ticket(1, day)))).run(repair, noProgress)

            coVerifyOrder {
                coordinator.withMutation<AffectedRange?>(any())
                pruner.pruneExcludedWorkouts(today.minusDays(30), today, "Watch", ZoneId.of("UTC"))
                resync.execute(true, AffectedRange(day, day), null, any())
                settings.updateSelectedWorkoutRepairCompleted(true)
            }
        }

    @Test
    fun `dates follow the scoring zone`() =
        runTest {
            givenPreferences(watchSelected.copy(scoringZoneId = "Pacific/Kiritimati"))
            coEvery { pruner.pruneExcludedWorkouts(any(), any(), any(), any()) } returns null

            orchestrator().run(repair, noProgress)

            val tomorrow = today.plusDays(1)
            coVerify(exactly = 1) {
                pruner.pruneExcludedWorkouts(tomorrow.minusDays(30), tomorrow, "Watch", ZoneId.of("Pacific/Kiritimati"))
            }
        }

    @Test
    fun `a failed recompute retries and leaves the repair open`() =
        runTest {
            givenPreferences(watchSelected)
            coEvery { pruner.pruneExcludedWorkouts(any(), any(), any(), any()) } returns null
            givenResyncReturns(Result.Failure("boom", "ERR"))

            val outcome = orchestrator(pendingBatches(listOf(ticket(1, today)))).run(repair, noProgress)

            assertEquals(HistoricalRecomputeOutcome.RETRY, outcome)
            coVerify(exactly = 0) { settings.updateSelectedWorkoutRepairCompleted(any()) }
        }

    private fun verifyPrunes(times: Int) {
        coVerify(exactly = times) { pruner.pruneExcludedWorkouts(any(), any(), any(), any()) }
    }
}
