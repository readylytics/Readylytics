package app.readylytics.health.core.scoring.domain.calculation

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeartRateZoneSharesTest {
    private data class Sample(
        val timeMs: Long,
        val zone: Int,
    )

    private fun shares(vararg samples: Sample) =
        calculateZoneShares(samples.toList(), timeMs = Sample::timeMs, zone = Sample::zone)

    @Test
    fun `fewer than two samples cover no time`() {
        assertTrue(shares().isEmpty())
        assertTrue(shares(Sample(0L, 1)).isEmpty())
    }

    @Test
    fun `a segment counts towards the zone of its first sample`() {
        val result = shares(Sample(0L, 1), Sample(30_000L, 2), Sample(120_000L, 3))

        assertEquals(
            mapOf(1 to HeartRateZoneShare(30_000L, 0.25f), 2 to HeartRateZoneShare(90_000L, 0.75f)),
            result,
        )
    }

    @Test
    fun `a gap of exactly ten minutes counts and one millisecond more does not`() {
        assertEquals(
            MAX_ZONE_SEGMENT_MS,
            shares(Sample(0L, 2), Sample(MAX_ZONE_SEGMENT_MS, 2)).getValue(2).durationMs,
        )
        assertTrue(shares(Sample(0L, 2), Sample(MAX_ZONE_SEGMENT_MS + 1, 2)).isEmpty())
    }

    @Test
    fun `a gap is left out of the shares of the other segments`() {
        val result = shares(Sample(0L, 1), Sample(60_000L, 4), Sample(3_600_000L, 1), Sample(3_660_000L, 1))

        assertEquals(mapOf(1 to HeartRateZoneShare(120_000L, 1f)), result)
    }

    @Test
    fun `samples with the same or an earlier time add nothing`() {
        assertTrue(shares(Sample(5_000L, 1), Sample(5_000L, 1)).isEmpty())
        assertTrue(shares(Sample(5_000L, 1), Sample(4_000L, 1)).isEmpty())
    }

    @Test
    fun `a zone reached only by zero length segments keeps an empty share`() {
        val result = shares(Sample(0L, 1), Sample(0L, 2), Sample(1_000L, 2))

        assertEquals(mapOf(1 to HeartRateZoneShare(0L, 0f), 2 to HeartRateZoneShare(1_000L, 1f)), result)
    }
}
