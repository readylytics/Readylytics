package app.readylytics.health.core.model.domain.model

import app.readylytics.health.core.model.domain.preferences.UnitSystem
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NormalRangeTest {
    private val hrvBands = hrvZoneBandsForBaseline(baseline = 27, optimalRatio = 1.1f, warningRatio = 0.89f)
    private val rhrBands = rhrZoneBandsForBaseline(baseline = 58, optimalRatio = 0.95f, warningRatio = 1.05f)

    @Test
    fun `zone of a value honours which end of a band is included`() {
        val bands = spo2ReferenceZoneBands()
        assertEquals(HealthZone.CRITICAL, bands.zoneOf(89.9f))
        assertEquals(HealthZone.WARNING, bands.zoneOf(90f))
        assertEquals(HealthZone.NEUTRAL, bands.zoneOf(95f))
        assertEquals(HealthZone.OPTIMAL, bands.zoneOf(98f))
    }

    @Test
    fun `zone of a value agrees with the status of the assessment`() {
        (15..40).forEach { value ->
            val status = assessHrv(value, 27, optimalRatio = 1.1f, warningRatio = 0.89f).status
            assertEquals(status, hrvBands.zoneOf(value.toFloat())?.toMetricStatus(), "HRV $value")
        }
        (45..75).forEach { value ->
            val status = assessRhr(value, 58, optimalRatio = 0.95f, warningRatio = 1.05f).status
            assertEquals(status, rhrBands.zoneOf(value.toFloat())?.toMetricStatus(), "RHR $value")
        }
    }

    @Test
    fun `no bands means no zone and no normal range`() {
        assertNull(emptyList<ZoneBand>().zoneOf(50f))
        assertNull(emptyList<ZoneBand>().normalRange(NormalRangeBasis.REFERENCE))
    }

    @Test
    fun `personal range is neutral and reference range is optimal`() {
        assertEquals(HealthZone.NEUTRAL, hrvBands.normalRange(NormalRangeBasis.PERSONAL_BASELINE)?.zone)
        assertEquals(98.0, spo2ReferenceZoneBands().normalRange(NormalRangeBasis.REFERENCE)?.lowerBound)
    }

    @Test
    fun `neighbouring bands of the same zone join into one range`() {
        val bands =
            listOf(
                ZoneBand(5.0, 25.0, HealthZone.OPTIMAL, includesMaximum = true),
                ZoneBand(-10.0, 5.0, HealthZone.OPTIMAL),
                ZoneBand(-30.0, -10.0, HealthZone.WARNING),
            )
        val range = bands.normalRange(NormalRangeBasis.REFERENCE)
        assertEquals(ZoneBand(-10.0, 25.0, HealthZone.OPTIMAL, includesMaximum = true), range)
    }

    @Test
    fun `position tells on which side of the range a value is`() {
        val range = requireNotNull(hrvBands.normalRange(NormalRangeBasis.PERSONAL_BASELINE))
        assertEquals(RangePosition.BELOW, range.positionOf(24f))
        assertEquals(RangePosition.WITHIN, range.positionOf(25f))
        assertEquals(RangePosition.WITHIN, range.positionOf(29f))
        assertEquals(RangePosition.ABOVE, range.positionOf(30f))
    }

    @Test
    fun `display bounds round towards the inside of the range`() {
        val hrv = requireNotNull(hrvBands.normalRange(NormalRangeBasis.PERSONAL_BASELINE)).displayBounds(0)
        assertEquals(DisplayBounds(BigDecimal(25), BigDecimal(29)), hrv)
        val rhr = requireNotNull(rhrBands.normalRange(NormalRangeBasis.PERSONAL_BASELINE)).displayBounds(0)
        assertEquals(DisplayBounds(BigDecimal(56), BigDecimal(60)), rhr)
    }

    @Test
    fun `an excluded bound moves one step inside and an open end stays open`() {
        val excluded = ZoneBand(20.0, 30.0, HealthZone.NEUTRAL, includesMinimum = false)
        assertEquals(DisplayBounds(BigDecimal("20.1"), BigDecimal("29.9")), excluded.displayBounds(1))
        val open = ZoneBand(98.0, Double.POSITIVE_INFINITY, HealthZone.OPTIMAL)
        assertEquals(DisplayBounds(BigDecimal(98), null), open.displayBounds(0))
    }

    @Test
    fun `only warning and poor need attention`() {
        assertEquals(
            listOf(MetricStatus.WARNING, MetricStatus.POOR),
            MetricStatus.entries.filter(MetricStatus::needsAttention),
        )
    }

    @Test
    fun `body temperature bands agree with its status`() {
        val assessment = assessBodyTemperature(36.9f, 36.5f, 0.5f, UnitSystem.METRIC)
        val bands = requireNotNull(assessment.zoneBands)
        listOf(35.9f, 36.0f, 36.1f, 36.5f, 36.9f, 37.0f, 37.4f).forEach { value ->
            val status = bodyTemperatureStatus(value, 36.5f, 0.5f)
            assertEquals(status, bands.zoneOf(value)?.toMetricStatus(), "$value °C")
        }
    }

    @Test
    fun `body temperature bands use the display unit and need a baseline`() {
        val imperial = assessBodyTemperature(36.9f, 37f, 0.5f, UnitSystem.IMPERIAL).zoneBands
        val range = requireNotNull(imperial?.normalRange(NormalRangeBasis.PERSONAL_BASELINE))
        assertEquals(97.7, range.lowerBound, absoluteTolerance = 0.001)
        assertEquals(99.5, range.upperBound, absoluteTolerance = 0.001)
        assertNull(assessBodyTemperature(36.9f, null, 0.5f, UnitSystem.METRIC).zoneBands)
    }
}
