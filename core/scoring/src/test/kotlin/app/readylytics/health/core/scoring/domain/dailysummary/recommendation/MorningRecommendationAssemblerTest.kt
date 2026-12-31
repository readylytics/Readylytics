package app.readylytics.health.core.scoring.domain.dailysummary.recommendation

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationDecision
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationReason
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationSnapshot
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationState
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringDayContext
import app.readylytics.health.core.scoring.domain.scoring.SleepMetricsRequest
import io.mockk.coEvery
import io.mockk.slot
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Wake-time anchoring, session selection and failure propagation of the morning snapshot. */
internal class MorningRecommendationAssemblerTest : MorningRecommendationTestFixture() {
    @Test
    fun `an afternoon nap and an evening workout leave the snapshot unchanged`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(listOf(runningWorkout, cyclingWorkout, eveningRow))
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)
            val morningOnly = assembler().assembleSnapshot(context())

            stubFatigue(listOf(seedWorkout, eveningWorkout))
            stubSessions(priorNights + morningSession + afternoonNap)
            stubLoadHistory(workoutToday = eveningWorkout.trimp)
            // The stored row the day's later runs start from already carries that workout's load.
            val endOfDay = assembler().assembleSnapshot(context(DailySummary(date = date, loadScoreWorkoutOnly = 0f)))

            assertEquals(morningOnly, endOfDay)
            assertEquals(WorkoutRecommendationState.HARDER, morningOnly.decision.state)
            assertEquals("main", morningOnly.wakeSessionId)
            assertEquals(wakeMs, morningOnly.wakeTimeMs)
        }

    @Test
    fun `sleep scoring is asked only for data through the selected wake time`() =
        runTest {
            val captured = slot<SleepMetricsRequest>()
            stubSleepMetrics(request = captured)
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout, eveningWorkout))
            stubSessions(priorNights + morningSession + afternoonNap)

            assembler().assembleSnapshot(context())

            assertEquals(wakeMs, captured.captured.dayEndMs)
            assertEquals(setOf("main"), captured.captured.currentSessionIds)
            assertTrue(captured.captured.prefetchedSessions.orEmpty().all { it.endTime <= wakeMs })
        }

    @Test
    fun `a historical replay reproduces the day-at-a-time snapshot, including on a reused instance`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(listOf(runningWorkout, cyclingWorkout, eveningRow))
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)
            val live = assembler().assembleSnapshot(context())

            // Replay months later: the whole day, and everything after it, is now on disk.
            stubFatigue(listOf(seedWorkout, eveningWorkout))
            stubSessions(priorNights + morningSession + afternoonNap)
            val replayed = assembler()
            assertEquals(live, replayed.assembleSnapshot(context()))
            assertEquals(live, replayed.assembleSnapshot(context()))
        }

    @Test
    fun `an unrecorded average heart rate is omitted rather than reported as zero`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(listOf(cyclingWorkout.copy(avgHr = 0f)))
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            val snapshot = assembler().assembleSnapshot(context())

            assertEquals(listOf("bike"), snapshot.examples.map { it.workoutId })
            assertNull(snapshot.examples.single().averageHr)
        }

    @Test
    fun `examples come from the thirty days before wake, never from later that day`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(listOf(runningWorkout, cyclingWorkout, eveningRow))
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            val snapshot = assembler().assembleSnapshot(context())

            assertEquals(listOf("bike", "run"), snapshot.examples.map { it.workoutId })
            assertEquals(140f, snapshot.examples.first().averageHr)
        }

    @Test
    fun `an existing snapshot keeps its source session but re-reads its corrected data`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            val correctedWake = date.atTime(6, 30).atZone(zone).toInstant().toEpochMilli()
            val corrected = morningSession.copy(endTime = correctedWake)
            val closerToHabit = sleepData("second", endMs = wakeMs, durationMinutes = 200)
            stubSessions(priorNights + corrected + closerToHabit)

            val previous =
                WorkoutRecommendationSnapshot(
                    wakeSessionId = "main",
                    wakeTimeMs = wakeMs,
                    decision = WorkoutRecommendationDecision(WorkoutRecommendationState.HARDER),
                )
            val snapshot = assembler().assembleSnapshot(context(), previous)

            assertEquals("main", snapshot.wakeSessionId)
            assertEquals(correctedWake, snapshot.wakeTimeMs)
        }

    @Test
    fun `a deleted source session forces a fresh selection`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            val previous =
                WorkoutRecommendationSnapshot(
                    wakeSessionId = "deleted",
                    wakeTimeMs = wakeMs - HOUR_MS,
                    decision = WorkoutRecommendationDecision(WorkoutRecommendationState.HARDER),
                )
            val snapshot = assembler().assembleSnapshot(context(), previous)

            assertEquals("main", snapshot.wakeSessionId)
            assertEquals(wakeMs, snapshot.wakeTimeMs)
        }

    @Test
    fun `the sleeping HR baseline is re-derived at the wake time, not taken from the day-scoped context`() =
        runTest {
            val captured = slot<SleepMetricsRequest>()
            stubSleepMetrics(request = captured)
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession + afternoonNap)

            assembler().assembleSnapshot(context())

            // 52f is ScoringDayContext.initialBaselines.sleepingHrBaselineValue, computed over the whole
            // day; forwarding it would let the 14:00 nap move zRhr and with it ILLNESS_ONSET.
            assertEquals(BOUNDED_RHR_BASELINE, captured.captured.sleepingHrBaselineValue)
            assertTrue(captured.captured.forceLiveBaselines)
        }

    @Test
    fun `a same-day-later sleep record cannot move the rhr baseline or the recovery flags`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))

            stubSessions(priorNights + morningSession)
            val morningOnly = assembler().assembleSnapshot(context())

            // A long afternoon sleep with its own HR data: if the RHR baseline window still ran to
            // next-day midnight it would absorb this record.
            stubSessions(priorNights + morningSession + afternoonNap)
            val withLaterRecord = assembler().assembleSnapshot(context())

            assertEquals(morningOnly, withLaterRecord)
            assertEquals(WorkoutRecommendationState.HARDER, morningOnly.decision.state)
            assertTrue(morningOnly.decision.reasons.none { it == WorkoutRecommendationReason.POSSIBLE_ILLNESS })
        }

    @Test
    fun `freezing the day's baseline snapshot does not change the snapshot`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(listOf(runningWorkout, cyclingWorkout))
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)

            // First assembly of the day: nothing frozen yet, baselines resolved live.
            val beforeFreeze = assembler().assembleSnapshot(context())

            // Every later assembly: the daily pipeline has since stamped baselineCalculatedAtDate,
            // whose snapshot was bounded at next-day midnight rather than at wake.
            val frozen =
                DailySummary(
                    date = date,
                    baselineCalculatedAtDate = date,
                    hrvMuMssd = 3.9f,
                    hrvSigmaMssd = 0.3f,
                    rhrBpm = 61f,
                    rhrSigma = 2f,
                    snapshotProfile = prefs.physiologyProfile.name,
                )
            val afterFreeze = assembler().assembleSnapshot(context(frozen))

            assertEquals(beforeFreeze, afterFreeze)
            assertEquals(WorkoutRecommendationState.HARDER, beforeFreeze.decision.state)
        }

    @Test
    fun `a fallback source picked without a baseline is not pinned once a baseline appears`() =
        runTest {
            stubSleepMetrics()
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            val earlyEndMs = date.atTime(3, 0).atZone(zone).toInstant().toEpochMilli()
            val earlySegment = sleepData("early", endMs = earlyEndMs, durationMinutes = 200)

            // Day 1: no prior history, so no circadian baseline. Selection degenerates to the
            // earliest end time, which is the 03:00 segment rather than the real morning wake.
            stubSessions(listOf(earlySegment, morningSession))
            val degraded = assembler().assembleSnapshot(context())
            assertEquals(WorkoutRecommendationState.NO_CIRCADIAN_BASELINE, degraded.decision.state)
            assertEquals("early", degraded.wakeSessionId)

            // Backfill later supplies the prior nights, so a baseline now resolves for the same day.
            stubSessions(priorNights + earlySegment + morningSession)
            val recovered = assembler().assembleSnapshot(context(), degraded)

            assertEquals(WorkoutRecommendationState.HARDER, recovered.decision.state)
            assertEquals("main", recovered.wakeSessionId)
            assertEquals(wakeMs, recovered.wakeTimeMs)
        }

    @Test
    fun `previous-core offset lookup skips a later nap and uses the earlier core`() =
        runTest {
            val captured = slot<SleepMetricsRequest>()
            stubSleepMetrics(request = captured)
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))

            // The night before, a genuine 8h core, stamped with a distinct travel offset.
            val previousCore =
                sleepData("previous-core", endMs = wakeMs - DAY_MS, durationMinutes = 480)
                    .copy(endZoneOffsetSeconds = 3_600)
            // An evening nap the same calendar day as previousCore but chronologically LATER --
            // exactly the "later nap ranks as most recent" failure mode this test guards against
            // (WP-14/C4 fix round 1). A short nap never outranks the 8h core as that day's canonical
            // cluster, so it must never be picked as the previous-core offset evidence.
            val laterNap =
                sleepData("later-nap", endMs = wakeMs - DAY_MS + 12 * HOUR_MS, durationMinutes = 60)
                    .copy(endZoneOffsetSeconds = 0)
            stubSessions(priorNights.drop(1) + previousCore + laterNap + morningSession)

            assembler().assembleSnapshot(context())

            assertEquals(3_600, captured.captured.core.previousCoreEndZoneOffsetSeconds)
        }

    @Test
    fun `an operational read failure propagates instead of reporting no data`() =
        runTest {
            coEvery { sleepSessionRepository.getInRange(any(), any()) } throws IllegalStateException("db closed")

            assertFailsWith<IllegalStateException> { assembler().assemble(context()) }
        }

    @Test
    fun `cancellation propagates`() =
        runTest {
            stubHrv()
            stubWorkouts(emptyList())
            stubFatigue(listOf(seedWorkout))
            stubSessions(priorNights + morningSession)
            stubBaselines()
            coEvery { computeSleepMetrics(any()) } throws CancellationException("cancelled")

            assertFailsWith<CancellationException> { assembler().assemble(context()) }
        }
}
