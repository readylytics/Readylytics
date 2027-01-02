package app.readylytics.health.core.ui.components

import app.readylytics.health.core.model.domain.model.BucketZoneBands
import app.readylytics.health.core.model.domain.model.HealthZone
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.RangePosition
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.ui.common.DailyDataPoint
import org.junit.Test
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrendReadingsTest {
    private val period = TrendPeriod(startMs = 0, days = 7)
    private val slots = trendSlots(period, ZoneOffset.UTC)

    private fun bandsAround(baseline: Double) =
        listOf(
            ZoneBand(Double.NEGATIVE_INFINITY, baseline - 2, HealthZone.WARNING),
            ZoneBand(baseline - 2, baseline + 2, HealthZone.NEUTRAL, includesMaximum = true),
            ZoneBand(baseline + 2, Double.POSITIVE_INFINITY, HealthZone.OPTIMAL, includesMinimum = false),
        )

    private val data =
        TrendChartData(
            points =
                listOf(
                    DailyDataPoint(0, 24f),
                    DailyDataPoint(1, null),
                    DailyDataPoint(2, 30f),
                    DailyDataPoint(6, 41f),
                ),
            period = period,
            reference =
                TrendReference(
                    kind = ReferenceKind.BASELINE,
                    value = 40f,
                    perPeriod = listOf(DailyDataPoint(0, 27f), DailyDataPoint(3, 30f)),
                ),
            zones =
                TrendZones(
                    basis = NormalRangeBasis.PERSONAL_BASELINE,
                    bands = bandsAround(40.0),
                    perBucket =
                        listOf(
                            BucketZoneBands(0, 1, bandsAround(27.0)),
                            BucketZoneBands(3, 4, bandsAround(30.0)),
                        ),
                ),
        )
    private val readings = data.toReadings(slots)

    @Test
    fun `each day is judged by its own baseline`() {
        val first = requireNotNull(readings.at(0))
        assertEquals(27f, first.reference)
        assertEquals(MetricStatus.WARNING, first.status)
        assertEquals(RangePosition.BELOW, first.rangePosition)
    }

    @Test
    fun `a past day without a baseline is not judged`() {
        val day = requireNotNull(readings.at(2))
        assertNull(day.reference)
        assertNull(day.status)
        assertNull(day.rangePosition)
    }

    @Test
    fun `a day newer than the last baseline uses the current one`() {
        val latest = requireNotNull(readings.at(readings.latestSlot))
        assertEquals(40f, latest.reference)
        assertEquals(MetricStatus.NEUTRAL, latest.status)
        assertEquals(RangePosition.WITHIN, latest.rangePosition)
    }

    @Test
    fun `only days that need attention are marked`() {
        assertEquals(mapOf(0 to MetricStatus.WARNING), readings.attention)
    }

    @Test
    fun `days without a value have no reading`() {
        assertEquals(listOf(0, 2, 6), readings.all.map { it.slot })
        assertNull(readings.at(1))
        assertNull(readings.at(null))
    }
}
