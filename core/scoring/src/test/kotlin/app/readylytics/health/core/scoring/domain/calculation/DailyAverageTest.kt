package app.readylytics.health.core.scoring.domain.calculation

import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DailyAverageTest {
    private data class Reading(
        val time: Instant,
        val value: Int,
    )

    private val start = LocalDate.of(2026, 3, 27)
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun reading(
        time: String,
        value: Int,
    ) = Reading(Instant.parse(time), value)

    private fun average(
        vararg readings: Reading,
        zoneId: ZoneId = berlin,
    ) = averageByDay(readings.toList(), start, zoneId, time = Reading::time, value = { it.value.toDouble() })

    @Test
    fun `no records give no days`() {
        assertTrue(average().isEmpty())
    }

    @Test
    fun `averages keep their fraction`() {
        assertEquals(
            listOf(DailyAverage(0, 120.5f)),
            average(reading("2026-03-27T08:00:00Z", 120), reading("2026-03-27T18:00:00Z", 121)),
        )
    }

    @Test
    fun `days are ordered and days without a record are left out`() {
        assertEquals(
            listOf(DailyAverage(0, 1f), DailyAverage(3, 3f)),
            average(reading("2026-03-30T08:00:00Z", 3), reading("2026-03-27T08:00:00Z", 1)),
        )
    }

    @Test
    fun `midnight in the given zone separates two days`() {
        val beforeMidnight = reading("2026-03-27T22:59:59Z", 1)
        val atMidnight = reading("2026-03-27T23:00:00Z", 2)

        assertEquals(listOf(DailyAverage(0, 1f), DailyAverage(1, 2f)), average(beforeMidnight, atMidnight))
        assertEquals(
            listOf(DailyAverage(0, 1.5f)),
            average(beforeMidnight, atMidnight, zoneId = ZoneId.of("UTC")),
        )
    }

    @Test
    fun `the 23 hour day of the clock change is one day`() {
        assertEquals(
            listOf(DailyAverage(2, 1f), DailyAverage(3, 2f)),
            average(reading("2026-03-29T21:59:59Z", 1), reading("2026-03-29T22:00:00Z", 2)),
        )
    }
}
