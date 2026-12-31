package app.readylytics.health.core.scoring.domain.dailysummary.recommendation

import app.readylytics.health.core.model.domain.model.RecoveryFlag
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationReason
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationState
import app.readylytics.health.core.model.domain.repository.WorkoutData
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.WorkoutLoadLevel
import app.readylytics.health.core.scoring.domain.scoring.SleepMetricsRequest
import io.mockk.coEvery
import io.mockk.slot
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Which state, reasons and examples the assembled morning snapshot reports. */
internal class MorningRecommendationDecisionTest : MorningRecommendationTestFixture() {
    @Test
    fun `replacing the selected record's hrv changes the decision`() =
        runTest {
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            stubSleepMetrics(zLnHrv = 0.1f)
            val healthy = assembler().assembleSnapshot(context())
            stubSleepMetrics(zLnHrv = -2.4f)
            val suppressed = assembler().assembleSnapshot(context())

            assertEquals(WorkoutRecommendationState.HARDER, healthy.decision.state)
            assertEquals(WorkoutRecommendationState.EASY, suppressed.decision.state)
            assertTrue(WorkoutRecommendationReason.HRV_LOW in suppressed.decision.reasons)
            assertTrue(suppressed.examples.isEmpty())
        }

    @Test
    fun `an illness flag rests the day and drops examples`() =
        runTest {
            stubSleepMetrics(zLnHrv = -2.4f, flags = setOf(RecoveryFlag.ILLNESS_ONSET))
            stubHrv()
            stubWorkouts(listOf(runningWorkout, cyclingWorkout))
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            val snapshot = assembler().assembleSnapshot(context())

            assertEquals(WorkoutRecommendationState.REST, snapshot.decision.state)
            assertTrue(snapshot.examples.isEmpty())
        }

    @Test
    fun `no sleep record on the day reports no sleep without a wake anchor`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights)

            val snapshot = assembler().assembleSnapshot(context())

            assertEquals(WorkoutRecommendationState.NO_SLEEP, snapshot.decision.state)
            assertNull(snapshot.wakeSessionId)
            assertNull(snapshot.wakeTimeMs)
        }

    @Test
    fun `a missing nightly hrv reading reports no hrv`() =
        runTest {
            stubSleepMetrics()
            stubHrv(mean = 0f)
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            assertEquals(
                WorkoutRecommendationState.NO_HRV,
                assembler().assembleSnapshot(context()).decision.state,
            )
        }

    @Test
    fun `too few valid historical nights report calibrating`() =
        runTest {
            stubSleepMetrics()
            // 2 prior valid nights + tonight = 3, below the 7-night calibration gate.
            stubBaselines(validHistoricalDayCount = 2)
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            assertEquals(
                WorkoutRecommendationState.CALIBRATING,
                assembler().assembleSnapshot(context()).decision.state,
            )
        }

    @Test
    fun `too little prior history reports no circadian baseline`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights.take(2) + morningSession)

            val snapshot = assembler().assembleSnapshot(context())

            assertEquals(WorkoutRecommendationState.NO_CIRCADIAN_BASELINE, snapshot.decision.state)
            assertEquals("main", snapshot.wakeSessionId)
        }

    @Test
    fun `prior naps never stand in for a circadian baseline`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            val napHistory =
                (1..4).map { sleepData("nap-$it", endMs = wakeMs - it * DAY_MS, durationMinutes = 120) }
            stubSessions(napHistory + morningSession)

            assertEquals(
                WorkoutRecommendationState.NO_CIRCADIAN_BASELINE,
                assembler().assembleSnapshot(context()).decision.state,
            )
        }

    @Test
    fun `missing optional metrics produce easy rather than an unavailable state`() =
        runTest {
            stubSleepMetrics(sleepScore = null)
            stubHrv()
            stubWorkouts(listOf(runningWorkout))
            stubFatigue(emptyList(), unbackfilled = 1)
            stubSessions(priorNights + morningSession)

            val snapshot = assembler().assembleSnapshot(context())

            assertEquals(WorkoutRecommendationState.EASY, snapshot.decision.state)
            assertEquals(
                listOf(
                    WorkoutRecommendationReason.SLEEP_SCORE_MISSING,
                    WorkoutRecommendationReason.FATIGUE_MISSING,
                ),
                snapshot.decision.reasons,
            )
        }

    @Test
    fun `an unbackfilled canonical trimp row leaves fatigue unknown instead of low`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout), unbackfilled = 1)
            stubSessions(priorNights + morningSession)

            val snapshot = assembler().assembleSnapshot(context())

            assertEquals(WorkoutRecommendationState.EASY, snapshot.decision.state)
            assertEquals(listOf(WorkoutRecommendationReason.FATIGUE_MISSING), snapshot.decision.reasons)
        }

    @Test
    fun `a failed sleep-metrics pass yields no snapshot instead of aborting the day`() =
        runTest {
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)
            stubBaselines()
            coEvery { computeSleepMetrics(any()) } returns Result.failure("boom", "SLEEP_METRICS_ERROR")

            // Not an exception: throwing here would abort the whole day's scoring, and during the
            // scoring-version 4->5 backfill one deterministically-failing day would fail every
            // retained-history recompute pass forever.
            assertNull(assembler().assemble(context()))
        }

    @Test
    fun `a day's first run judges readiness on real load rather than a missing stored score`() =
        runTest {
            val captured = slot<SleepMetricsRequest>()
            stubSleepMetrics(request = captured)
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            val snapshot = assembler().assembleSnapshot(context(summary = null))

            assertEquals(100f, captured.captured.loadScore)
            assertEquals(WorkoutRecommendationState.HARDER, snapshot.decision.state)
        }

    @Test
    fun `readiness follows the user's active load source`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)
            stubLoadHistory(everydayYesterday = 900f)

            val workoutOnly =
                assembler().assembleSnapshot(
                    context(prefs = prefs.copy(strainLoadSourceMode = LoadSourceMode.WORKOUT_ONLY)),
                )
            val everyday =
                assembler().assembleSnapshot(
                    context(prefs = prefs.copy(strainLoadSourceMode = LoadSourceMode.EVERYDAY_HEART_RATE)),
                )

            assertEquals(WorkoutRecommendationState.HARDER, workoutOnly.decision.state)
            assertEquals(WorkoutRecommendationState.EASY, everyday.decision.state)
            assertEquals(listOf(WorkoutRecommendationReason.READINESS_LOW), everyday.decision.reasons)
        }

    @Test
    fun `hrv below the user's optimal threshold is moderate, with only moderate examples`() =
        runTest {
            stubSleepMetrics()
            stubHrv(mean = 52f)
            stubWorkouts(listOf(runningWorkout, cyclingWorkout))
            coEvery { displayMetrics.execute(any(), any(), any(), any()) } answers {
                val isRun = firstArg<WorkoutData>().id == "run"
                metricsFor(if (isRun) WorkoutLoadLevel.MODERATE else WorkoutLoadLevel.HARD)
            }
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            val snapshot = assembler().assembleSnapshot(context())
            val lowerThreshold =
                assembler().assembleSnapshot(context(prefs = prefs.copy(hrvOptimalThreshold = 1.04f)))

            assertEquals(WorkoutRecommendationState.MODERATE, snapshot.decision.state)
            assertEquals(listOf(WorkoutRecommendationReason.HRV_NOT_OPTIMAL), snapshot.decision.reasons)
            assertEquals(listOf("run"), snapshot.examples.map { it.workoutId })
            assertEquals(WorkoutRecommendationState.HARDER, lowerThreshold.decision.state)
        }
}
