package app.readylytics.health.core.ui.components

import app.readylytics.health.core.model.domain.model.BucketZoneBands
import app.readylytics.health.core.model.domain.model.HealthZone
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.ZoneBand
import org.junit.Test
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NormalRangeSegmentsTest {
    private val slots = trendSlots(TrendPeriod(startMs = 0, days = 7), ZoneOffset.UTC)

    private fun band(around: Double) = ZoneBand(around - 2, around + 2, HealthZone.NEUTRAL)

    private fun zones(vararg days: Int) =
        TrendZones(
            basis = NormalRangeBasis.PERSONAL_BASELINE,
            bands = emptyList(),
            perBucket = days.map { BucketZoneBands(it, it + 1, listOf(band(50.0 + it))) },
        )

    @Test
    fun `a fixed range spans the whole chart`() {
        val zones = TrendZones(NormalRangeBasis.REFERENCE, listOf(ZoneBand(98.0, 100.0, HealthZone.OPTIMAL)))
        val segment = zones.normalRangeSegments(slots).single()

        assertEquals(Double.NEGATIVE_INFINITY, segment.start)
        assertEquals(Double.POSITIVE_INFINITY, segment.end)
        assertEquals(listOf(0, 6), segment.points.map { it.slot })
    }

    @Test
    fun `a range for every day is one piece that reaches both edges`() {
        val segment = zones(0, 1, 2, 3, 4, 5, 6).normalRangeSegments(slots).single()

        assertEquals(Double.NEGATIVE_INFINITY, segment.start)
        assertEquals(Double.POSITIVE_INFINITY, segment.end)
        assertEquals(7, segment.points.size)
    }

    @Test
    fun `the range breaks where a day has no baseline`() {
        val segments = zones(1, 2, 5).normalRangeSegments(slots)

        assertEquals(listOf(0.5 to 2.5, 4.5 to 5.5), segments.map { it.start to it.end })
    }

    @Test
    fun `no zone that counts as normal means nothing to draw`() {
        val zones = TrendZones(NormalRangeBasis.REFERENCE, listOf(band(50.0)))
        assertTrue(zones.normalRangeSegments(slots).isEmpty())
    }
}
