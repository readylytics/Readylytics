package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.model.HeartRateRecord
import app.readylytics.health.core.model.domain.model.RecordType
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.WakeRestingHrCache
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WakeRestingHrCalculatorTest {
    private val repository = mockk<ScoringHistoryRepository>()
    private val calculator = WakeRestingHrCalculator(repository)
    private val berlin = ZoneId.of("Europe/Berlin")
    private val scoreDay = LocalDate.of(2026, 6, 2)
    private val wake = Instant.parse("2026-06-02T05:00:00Z").toEpochMilli()
    private val night = CoreSleepSpan(startMs = wake - 8 * 60 * MINUTE, endMs = wake, scoreDay = scoreDay)

    private fun sample(
        atMs: Long,
        bpm: Int,
        type: RecordType = RecordType.SLEEP,
    ) = HeartRateRecord(
        id = "$atMs-$bpm",
        timestampMs = atMs,
        beatsPerMinute = bpm,
        recordType = type.name,
        sessionId = null,
    )

    private fun perMinute(
        fromMinute: Int,
        toMinute: Int,
        bpm: Int,
        type: RecordType = RecordType.SLEEP,
    ) = (fromMinute until toMinute).map { sample(wake + it * MINUTE, bpm, type) }

    /** Behaves like the DAO, but inclusive at the end, so the calculator has to apply its own bound. */
    private fun store(records: List<HeartRateRecord>) {
        coEvery { repository.getHeartRateRecordsByTimeRange(any(), any()) } answers {
            records.filter { it.timestampMs in firstArg<Long>()..secondArg<Long>() }
        }
    }

    private suspend fun restingHr(
        window: RestingHrWindow = RestingHrWindow.DEFAULT,
        core: CoreSleepSpan = night,
    ) = calculator.calculate(core, window, berlin)

    @Test
    fun `default window is 30 minutes before to 10 minutes after waking`() =
        runTest {
            store(perMinute(-120, -30, 40) + perMinute(-30, 10, 56) + perMinute(10, 60, 90))

            assertEquals(56, restingHr())
        }

    @Test
    fun `window start is inclusive and window end exclusive`() =
        runTest {
            val window = RestingHrWindow(beforeMinutes = 10, afterMinutes = 0)
            store(
                listOf(-11 to 40, -10 to 50, -5 to 60, -1 to 70, 0 to 99).map { (minute, bpm) ->
                    sample(wake + minute * MINUTE, bpm)
                },
            )

            assertEquals(60, restingHr(window))
        }

    @Test
    fun `dense sampling after waking does not outweigh the calm minutes`() =
        runTest {
            val everySecondAfterWaking = (0 until 600).map { sample(wake + it * 1_000L, 85, RecordType.RESTING) }
            store(perMinute(-30, 0, 55) + everySecondAfterWaking)

            assertEquals(55, restingHr())
        }

    @Test
    fun `a workout right after waking is ignored`() =
        runTest {
            store(perMinute(-3, 0, 57) + perMinute(0, 10, 95, RecordType.EXERCISE))

            assertEquals(57, restingHr())
        }

    @Test
    fun `implausible readings are ignored`() =
        runTest {
            store(perMinute(-3, 0, 57) + perMinute(0, 5, 101) + perMinute(5, 10, 29))

            assertEquals(57, restingHr())
        }

    @Test
    fun `fewer than three minutes of data give no value, however many samples they hold`() =
        runTest {
            store((0 until 120).map { sample(wake - 2 * MINUTE + it * 1_000L, 55) })

            assertNull(restingHr())
        }

    @Test
    fun `the window never reaches back before a short sleep`() =
        runTest {
            val shortSleep = night.copy(startMs = wake - 5 * MINUTE)
            store(perMinute(-30, -5, 80, RecordType.RESTING) + perMinute(-5, 0, 58))

            assertEquals(58, restingHr(RestingHrWindow(beforeMinutes = 30, afterMinutes = 0), shortSleep))
        }

    @Test
    fun `the window ends with the day of waking, on days of any length`() =
        runTest {
            // The German clock change makes 2026-03-29 a 23-hour day.
            val clockChange = LocalDate.of(2026, 3, 29)
            val dayEnd = clockChange.plusDays(1).atStartOfDay(berlin).toInstant().toEpochMilli()
            val lateWake = dayEnd - 5 * MINUTE
            val core = CoreSleepSpan(startMs = lateWake - 60 * MINUTE, endMs = lateWake, scoreDay = clockChange)
            store((-5 until 10).map { sample(lateWake + it * MINUTE, if (it < 5) 60 else 99) })

            assertEquals(60, restingHr(RestingHrWindow(beforeMinutes = 0, afterMinutes = 30), core))
            coVerify { repository.getHeartRateRecordsByTimeRange(lateWake, dayEnd) }
        }

    @Test
    fun `an early sleep that ends after its scoring day still has a resting HR`() =
        runTest {
            // 19:00 to 02:00 is scored on the day it started, before the evening cutoff.
            val start = Instant.parse("2026-06-02T17:00:00Z").toEpochMilli()
            val end = Instant.parse("2026-06-03T00:00:00Z").toEpochMilli()
            store((-30 until 10).map { sample(end + it * MINUTE, 57) })

            assertEquals(57, restingHr(core = CoreSleepSpan(start, end, scoreDay)))
        }

    @Test
    fun `raw samples and their per-minute averages give the same value`() {
        val raw =
            (-30 until 10).flatMap { minute ->
                listOf(-2, 0, 2).mapIndexed { i, offset ->
                    sample(wake + minute * MINUTE + i * 20_000L, 55 + minute.mod(7) + offset)
                }
            }
        val rolledUp = (-30 until 10).map { minute -> sample(wake + minute * MINUTE, 55 + minute.mod(7)) }
        val from = wake - 30 * MINUTE
        val to = wake + 10 * MINUTE

        assertEquals(wakeRestingHr(rolledUp, from, to), wakeRestingHr(raw, from, to))
    }

    @Test
    fun `the cache reads each window once, including windows without data`() =
        runTest {
            store(emptyList())
            val cache = WakeRestingHrCache()

            repeat(3) { assertNull(calculator.calculate(night, RestingHrWindow.DEFAULT, berlin, cache)) }

            coVerify(exactly = 1) { repository.getHeartRateRecordsByTimeRange(any(), any()) }
        }

    private companion object {
        const val MINUTE = 60_000L
    }
}
