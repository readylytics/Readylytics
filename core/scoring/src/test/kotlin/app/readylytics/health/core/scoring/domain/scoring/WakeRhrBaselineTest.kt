package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.HeartRateRecord
import app.readylytics.health.core.model.domain.model.RecordType
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.model.SleepHrSample
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepingHrCalculator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Wake-up RHR and sleeping HR share their nights but never their values. */
class WakeRhrBaselineTest {
    private val repository = mockk<ScoringHistoryRepository>()
    private val scoringCalculator =
        mockk<ScoringCalculator> {
            every { validateNight(any(), any(), any(), any(), any(), any()) } returns
                ScoringCalculator.NightValidationResult(
                    rmssdValid = true,
                    rhrValid = true,
                    durationValid = true,
                    stagesValid = true,
                    stagesSuspicious = false,
                    hrCoverageValid = true,
                )
        }
    private val computer = BaselineComputer(repository, scoringCalculator)
    private val today = LocalDate.of(2026, 6, 10)

    private fun midnight(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun night(day: LocalDate) =
        SleepSession(
            id = day.toString(),
            startTime = midnight(day) - 60 * MINUTE,
            endTime = midnight(day) + 420 * MINUTE,
            durationMinutes = 480,
            efficiency = 0.9f,
            deepSleepMinutes = 90,
            remSleepMinutes = 90,
            lightSleepMinutes = 270,
            awakeMinutes = 30,
        )

    /** Each night sleeps at [SLEEPING_BPM] and wakes at the given resting HR. */
    private fun store(wakeRhrByDay: Map<LocalDate, Int>) {
        val sessions = wakeRhrByDay.keys.map(::night).sortedBy { it.startTime }
        val wakeRecords =
            wakeRhrByDay.flatMap { (day, bpm) ->
                (-30L until 10L).map { minute ->
                    HeartRateRecord(
                        id = "$day-$minute",
                        timestampMs = night(day).endTime + minute * MINUTE,
                        beatsPerMinute = bpm,
                        recordType = RecordType.SLEEP.name,
                        sessionId = null,
                    )
                }
            }
        coEvery { repository.getSleepSessionsBetween(any(), any()) } returns sessions
        coEvery { repository.getSleepRmssdForSessionsMap(any()) } returns sessions.associate { it.id to listOf(50f) }
        coEvery { repository.getSleepHrProjectionForSessions(any()) } answers {
            firstArg<List<String>>().flatMap { id -> List(20) { SleepHrSample(id, SLEEPING_BPM) } }
        }
        coEvery { repository.getHeartRateRecordsByTimeRange(any(), any()) } answers {
            wakeRecords.filter { it.timestampMs in firstArg<Long>()..secondArg<Long>() }
        }
    }

    private suspend fun live(window: RestingHrWindow = RestingHrWindow.DEFAULT) = liveBaselines(window).wakeRhr

    private suspend fun liveBaselines(window: RestingHrWindow = RestingHrWindow.DEFAULT) =
        computer.computeHeartRateBaselinesBetween(
            fromMs = midnight(today),
            toMs = midnight(today.plusDays(1)),
            percentile = 5,
            restingHrWindow = window,
            zoneId = ZoneOffset.UTC,
        )

    @Test
    fun `is the median of the prior nights and excludes the scored night`() =
        runTest {
            store(mapOf(today.minusDays(3) to 54, today.minusDays(2) to 56, today.minusDays(1) to 61, today to 90))

            assertEquals(56f, live().bpm)
        }

    @Test
    fun `is null without prior nights instead of the population default`() =
        runTest {
            store(mapOf(today to 58))

            assertEquals(WakeRhrBaseline(bpm = null, sigma = null), live())
        }

    @Test
    fun `live and backfill agree on both baselines`() =
        runTest {
            store((1L..12L).associate { today.minusDays(it) to 50 + it.toInt() })
            coEvery { repository.getDailySummaryByDate(any(), any()) } returns null

            val backfill =
                computer
                    .computeBackfillBaselines(
                        listOf(DailySummary(date = today)),
                        percentile = 5,
                        zoneId = ZoneOffset.UTC,
                    )
                    .getValue(today)
            val liveSleepingHr =
                computer.computeSleepingHrBaselineBetween(
                    fromMs = midnight(today),
                    toMs = midnight(today.plusDays(1)),
                    percentile = 5,
                    zoneId = ZoneOffset.UTC,
                )

            assertEquals(live(), WakeRhrBaseline(backfill.rhrBpm, backfill.wakeRhrHistory.flooredRhrSigma()))
            assertEquals(56.5f, backfill.rhrBpm)
            assertEquals(liveSleepingHr, backfill.sleepingHrBpm)
            assertEquals(SLEEPING_BPM.toFloat(), backfill.sleepingHrBpm)
        }

    @Test
    fun `a night without readings around waking only leaves the wake-up baseline`() =
        runTest {
            store(mapOf(today.minusDays(1) to 57))
            coEvery { repository.getHeartRateRecordsByTimeRange(any(), any()) } returns emptyList()

            val backfill =
                computer
                    .computeBackfillBaselines(
                        listOf(DailySummary(date = today)),
                        percentile = 5,
                        zoneId = ZoneOffset.UTC,
                    )
                    .getValue(today)

            assertNull(backfill.rhrBpm)
            assertEquals(SLEEPING_BPM.toFloat(), backfill.sleepingHrBpm)
        }

    @Test
    fun `the same readings give the scored night and its baseline the same sleeping HR`() =
        runTest {
            // 5% of 51 readings lies exactly between two ranks, where two rounding rules would differ.
            store(mapOf(today.minusDays(1) to 57, today to 57))
            coEvery { repository.getSleepHrProjectionForSessions(any()) } answers {
                firstArg<List<String>>().flatMap { id -> (40..90).map { SleepHrSample(id, it) } }
            }

            val scoredNight = SleepingHrCalculator(repository).calculate(setOf(today.toString()), percentile = 5)
            val baseline = liveBaselines().sleepingHrBpm

            assertEquals(42, scoredNight)
            assertEquals(42f, baseline)
        }

    private companion object {
        const val MINUTE = 60_000L
        const val SLEEPING_BPM = 48
    }
}
