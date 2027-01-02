package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation.AffectedRange
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HistoricalRecomputeOrchestratorTest : HistoricalRecomputeOrchestratorTestBase() {
    private val today = LocalDate.of(2026, 9, 15)
    private val projection =
        HistoricalRecomputeRequest.TrainingReadinessProjection(TrainingReadinessConfig.fromStored(40f, .7f))
    private val recomputeOnly = HistoricalRecomputeRequest.Recompute(recomputeOnly = true)
    private val drainPending = recomputeOnly.copy(scope = RecomputeScope.PendingTickets)

    @Test
    fun `full resync ignores pending tickets and forwards run id and progress`() =
        runTest {
            val store = pendingBatches(listOf(ticket(1, today)))
            val progress = mutableListOf<Triple<ResyncPhase, Int, Int>>()
            coEvery { resync.execute(any(), any(), any(), any()) } coAnswers {
                arg<RecomputeProgress>(3)(ResyncPhase.INGEST, 1, 10)
                Result.Success(Unit)
            }

            val request = HistoricalRecomputeRequest.Recompute(runId = "run-123")
            val outcome =
                orchestrator(store).run(request) { phase, current, total ->
                    progress += Triple(phase, current, total)
                }

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, outcome)
            assertEquals(listOf(Triple(ResyncPhase.INGEST, 1, 10)), progress)
            coVerify(exactly = 1) { resync.execute(false, null, "run-123", any()) }
            coVerify(exactly = 0) { store.pending(any()) }
        }

    @Test
    fun `an explicit range runs once and leaves pending tickets alone`() =
        runTest {
            val range = AffectedRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31))
            val store = pendingBatches(listOf(ticket(1, today)))

            orchestrator(store).run(recomputeOnly.copy(scope = RecomputeScope.Range(range)), noProgress)

            coVerify(exactly = 1) { resync.execute(any(), any(), any(), any()) }
            coVerify(exactly = 1) { resync.execute(true, range, null, any()) }
            coVerify(exactly = 0) { store.pending(any()) }
        }

    @Test
    fun `a pending-tickets run spans the pending tickets`() =
        runTest {
            val store = pendingBatches(listOf(ticket(1, today.minusDays(3)), ticket(2, today.minusDays(5), today)))

            orchestrator(store).run(drainPending, noProgress)

            coVerify(exactly = 1) { resync.execute(true, AffectedRange(today.minusDays(5), today), null, any()) }
        }

    @Test
    fun `a pending-tickets run does nothing when nothing is pending`() =
        runTest {
            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator().run(drainPending, noProgress))

            coVerify(exactly = 0) { resync.execute(any(), any(), any(), any()) }
        }

    @Test
    fun `a full-history run covers the whole window even while tickets are pending`() =
        runTest {
            val store = pendingBatches(listOf(ticket(1, today.minusDays(3))))

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator(store).run(recomputeOnly, noProgress))

            coVerify(exactly = 1) { resync.execute(any(), any(), any(), any()) }
            coVerify(exactly = 1) { resync.execute(true, null, null, any()) }
        }

    @Test
    fun `draining continues until no ticket is pending`() =
        runTest {
            val store = pendingBatches(listOf(ticket(1, today.minusDays(2))), listOf(ticket(2, today.minusDays(1))))

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator(store).run(drainPending, noProgress))

            coVerify(exactly = 2) { resync.execute(any(), any(), any(), any()) }
            coVerify(exactly = 3) { store.pending(any()) }
        }

    @Test
    fun `draining first extends failed days to today, because newer days were scored without them`() =
        runTest {
            val store = pendingBatches(listOf(ticket(1, today.minusDays(14))))

            orchestrator(store).run(drainPending, noProgress)

            coVerifyOrder {
                store.extendTickets("FAILED_DAY", today)
                store.pending(any())
            }
        }

    @Test
    fun `draining stops when a run makes no progress on the tickets`() =
        runTest {
            val stuck = listOf(ticket(1, today))

            val outcome = orchestrator(pendingBatches(stuck, stuck, stuck)).run(drainPending, noProgress)

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, outcome)
            coVerify(exactly = 1) { resync.execute(any(), any(), any(), any()) }
        }

    @Test
    fun `expired tickets are discarded by scoring-zone date before tickets are read`() =
        runTest {
            givenPreferences(
                UserPreferences(retentionDaysEnabled = true, retentionDays = 30, scoringZoneId = "Pacific/Kiritimati"),
            )
            val store = pendingBatches()

            orchestrator(store).run(drainPending, noProgress)

            // 12:00 UTC is already the next day in Kiritimati (UTC+14).
            coVerifyOrder {
                store.discardBefore(today.plusDays(1).minusDays(30))
                store.pending(any())
            }
        }

    @Test
    fun `a failed run asks for a retry`() =
        runTest {
            givenResyncReturns(Result.Failure("error", "network error"))

            assertEquals(HistoricalRecomputeOutcome.RETRY, orchestrator().run(recomputeOnly, noProgress))
        }

    @Test
    fun `cancellation propagates`() =
        runTest {
            coEvery { resync.execute(any(), any(), any(), any()) } throws CancellationException("stopped")

            assertFailsWith<CancellationException> { orchestrator().run(recomputeOnly, noProgress) }
        }

    @Test
    fun `the diagnostic is recorded before running and resolves the ticket span`() =
        runTest {
            val pending = listOf(ticket(1, today.minusDays(1), today))
            val span = AffectedRange(today.minusDays(1), today)
            coEvery { resync.resolveExecutionRange(true, span) } returns span
            coEvery { recorder.recordIfLarge(any(), any(), any(), any()) } coAnswers {
                assertEquals(span, arg<suspend () -> AffectedRange?>(3)())
            }

            orchestrator(pendingBatches(pending, pending)).run(
                drainPending.copy(trigger = RecalcTrigger.STARTUP_PENDING_DIRTY, triggerDetail = "detail"),
                noProgress,
            )

            coVerifyOrder {
                recorder.recordIfLarge(RecalcTrigger.STARTUP_PENDING_DIRTY, "detail", true, any())
                resync.execute(any(), any(), any(), any())
            }
        }

    @Test
    fun `training readiness projection records the requested config as applied`() =
        runTest {
            val config = TrainingReadinessConfig.fromStored(100f, .9f)
            val progress = mutableListOf<Triple<ResyncPhase, Int, Int>>()
            coEvery { resync.executeTrainingReadinessProjection(config, any()) } coAnswers {
                secondArg<(Int, Int) -> Unit>()(1, 5)
                Result.Success(Unit)
            }

            val request = HistoricalRecomputeRequest.TrainingReadinessProjection(config)
            val outcome =
                orchestrator().run(request) { phase, current, total ->
                    progress += Triple(phase, current, total)
                }

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, outcome)
            assertEquals(listOf(Triple(ResyncPhase.RECOMPUTE, 1, 5)), progress)
            coVerify(exactly = 1) { settings.updateTrainingReadinessConfig(config) }
            coVerify(exactly = 0) { settings.updateScoringVersion(any()) }
            coVerify(exactly = 0) { settings.updateSleepScoreRecalcBaseline(any(), any(), any()) }
        }

    @Test
    fun `a failed training readiness projection leaves the applied config alone`() =
        runTest {
            coEvery { resync.executeTrainingReadinessProjection(any(), any()) } returns
                Result.Failure("error", "PROJECTION_ERROR")

            assertEquals(HistoricalRecomputeOutcome.RETRY, orchestrator().run(projection, noProgress))
            coVerify(exactly = 0) { settings.updateTrainingReadinessConfig(any()) }
        }

    @Test
    fun `failing to store the applied config fails the run`() =
        runTest {
            coEvery { resync.executeTrainingReadinessProjection(any(), any()) } returns Result.Success(Unit)
            coEvery { settings.updateTrainingReadinessConfig(any()) } throws
                IllegalStateException("datastore io failure")

            assertFailsWith<IllegalStateException> { orchestrator().run(projection, noProgress) }
        }
}
