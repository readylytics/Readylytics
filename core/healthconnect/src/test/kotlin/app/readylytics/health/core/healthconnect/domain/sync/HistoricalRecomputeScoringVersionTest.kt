package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.SettingsDefaults
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation.AffectedRange
import app.readylytics.health.core.model.domain.util.RetentionBounds
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** What a recompute persists afterwards: the scoring version, sleep baseline and applied config. */
class HistoricalRecomputeScoringVersionTest : HistoricalRecomputeOrchestratorTestBase() {
    private val fullResync = HistoricalRecomputeRequest.Recompute()
    private val recomputeOnly = HistoricalRecomputeRequest.Recompute(recomputeOnly = true)
    private val bounded =
        recomputeOnly.copy(
            scope = RecomputeScope.Range(AffectedRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 10))),
        )

    @Test
    fun `a full resync advances a stale version and marks the sleep baseline`() =
        runTest {
            givenPreferences(UserPreferences(scoringVersion = 3))

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator().run(fullResync, noProgress))

            verifyVersionBumps(1)
            coVerify(exactly = 1) {
                settings.updateSleepScoreRecalcBaseline(
                    SleepScoreWeightProfile.BALANCED,
                    SettingsDefaults.GOAL_SLEEP_HOURS,
                    SettingsDefaults.HYPERSOMNIA_ONSET_PERCENT,
                )
            }
        }

    @Test
    fun `a current version is not written again but the baseline still is`() =
        runTest {
            givenPreferences(UserPreferences(scoringVersion = SettingsDefaults.CURRENT_SCORING_VERSION))

            orchestrator().run(fullResync, noProgress)

            verifyVersionBumps(0)
            coVerify(exactly = 1) { settings.updateSleepScoreRecalcBaseline(any(), any(), any()) }
        }

    @Test
    fun `a failed run persists nothing`() =
        runTest {
            givenResyncReturns(Result.Failure("error", "resync failed"))

            assertEquals(HistoricalRecomputeOutcome.RETRY, orchestrator().run(fullResync, noProgress))

            verifyNothingPersisted()
        }

    @Test
    fun `a run that throws persists nothing`() =
        runTest {
            coEvery { resync.execute(any(), any(), any(), any()) } throws IllegalStateException("critical error")

            assertFailsWith<IllegalStateException> { orchestrator().run(fullResync, noProgress) }

            verifyNothingPersisted()
        }

    @Test
    fun `a bounded pass persists neither the version nor the sleep baseline`() =
        runTest {
            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator().run(bounded, noProgress))

            verifyNothingPersisted()
        }

    @Test
    fun `draining a pending ticket leaves the sleep baseline for a full pass`() =
        runTest {
            val store = pendingBatches(listOf(ticket(1, LocalDate.of(2026, 9, 14))))
            val drain = recomputeOnly.copy(scope = RecomputeScope.PendingTickets)

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator(store).run(drain, noProgress))

            verifyNothingPersisted()
        }

    @Test
    fun `a sleep setting changed during the run is not recorded as applied`() =
        runTest {
            val prefs = MutableStateFlow(UserPreferences(goalSleepHours = 8f))
            every { settings.userPreferences } returns prefs
            coEvery { resync.execute(any(), any(), any(), any()) } coAnswers {
                prefs.value = prefs.value.copy(goalSleepHours = 6f)
                Result.Success(Unit)
            }

            orchestrator().run(recomputeOnly, noProgress)

            coVerify(exactly = 1) { settings.updateSleepScoreRecalcBaseline(any(), 8f, any()) }
            coVerify(exactly = 0) { settings.updateSleepScoreRecalcBaseline(any(), 6f, any()) }
        }

    @Test
    fun `a recompute-only pass over the whole window advances the version`() =
        runTest {
            orchestrator().run(recomputeOnly, noProgress)

            verifyVersionBumps(1)
        }

    @Test
    fun `a bounded pass spanning the full retention window advances the version`() =
        runTest {
            orchestrator().run(spanning(UserPreferences()), noProgress)

            verifyVersionBumps(1)
        }

    @Test
    fun `the retention window follows the scoring zone and not the device zone`() =
        runTest {
            val deviceZone = TimeZone.getDefault()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu"))
                val prefs =
                    UserPreferences(
                        scoringVersion = 3,
                        scoringZoneId = "Europe/Berlin",
                        retentionDaysEnabled = true,
                        retentionDays = 30,
                    )
                givenPreferences(prefs)

                orchestrator().run(spanning(prefs), noProgress)

                verifyVersionBumps(1)
            } finally {
                TimeZone.setDefault(deviceZone)
            }
        }

    @Test
    fun `a failed bounded pass leaves the stale version for a later full pass`() =
        runTest {
            givenResyncReturns(Result.Failure("error", "resync failed"))
            assertEquals(HistoricalRecomputeOutcome.RETRY, orchestrator().run(bounded, noProgress))
            verifyVersionBumps(0)

            givenResyncReturns(Result.Success(Unit))
            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator().run(recomputeOnly, noProgress))
            verifyVersionBumps(1)
        }

    @Test
    fun `failing to persist the state does not fail the run`() =
        runTest {
            coEvery { settings.updateScoringVersion(any()) } throws IllegalStateException("datastore io failure")

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, orchestrator().run(fullResync, noProgress))
        }

    @Test
    fun `a missing applied config is initialised from the defaults, not from pending edits`() =
        runTest {
            givenPreferences(
                UserPreferences(
                    trainingReadinessResidualFatigueScale = 150f,
                    trainingReadinessLoadBalanceWeight = 0.82f,
                ),
            )

            orchestrator().run(fullResync, noProgress)

            coVerify(exactly = 1) {
                settings.updateTrainingReadinessConfig(
                    TrainingReadinessConfig.fromStored(
                        SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE,
                        SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT,
                    ),
                )
            }
        }

    @Test
    fun `an existing applied config is never overwritten`() =
        runTest {
            givenPreferences(
                UserPreferences(
                    trainingReadinessResidualFatigueScale = 150f,
                    trainingReadinessLoadBalanceWeight = 0.82f,
                    lastAppliedTrainingReadinessResidualFatigueScale = 125f,
                    lastAppliedTrainingReadinessLoadBalanceWeight = 0.85f,
                ),
            )

            orchestrator().run(fullResync, noProgress)

            coVerify(exactly = 0) { settings.updateTrainingReadinessConfig(any()) }
        }

    private fun spanning(prefs: UserPreferences) =
        recomputeOnly.copy(scope = RecomputeScope.Range(retainedWindow(prefs)))

    private fun retainedWindow(prefs: UserPreferences): AffectedRange {
        val today = LocalDate.now(clock.withZone(prefs.scoringZone()))
        return AffectedRange(RetentionBounds.resolveResyncStartDate(prefs, today), today)
    }

    private fun verifyVersionBumps(times: Int) {
        coVerify(exactly = times) { settings.updateScoringVersion(SettingsDefaults.CURRENT_SCORING_VERSION) }
    }

    private fun verifyNothingPersisted() {
        coVerify(exactly = 0) { settings.updateScoringVersion(any()) }
        coVerify(exactly = 0) { settings.updateSleepScoreRecalcBaseline(any(), any(), any()) }
    }
}
