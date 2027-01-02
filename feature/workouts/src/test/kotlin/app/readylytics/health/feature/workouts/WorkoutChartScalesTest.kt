package app.readylytics.health.feature.workouts

import app.readylytics.health.core.model.domain.workouts.FatigueCurvePoint
import app.readylytics.health.core.ui.common.DailyDataPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkoutChartScalesTest {
    private val delta = 1e-9

    @Test
    fun `training time is labelled in whole hours and shows at least one`() {
        assertEquals(listOf(0.0, 60.0, 120.0, 180.0), weeklyVolumeScale(listOf(DailyDataPoint(0, 200f))).ticks)
        assertEquals(60.0, weeklyVolumeScale(listOf(DailyDataPoint(0, 10f))).max, delta)
        assertEquals(60.0, weeklyVolumeScale(emptyList()).max, delta)
    }

    @Test
    fun `fatigue axis grows only above one hundred`() {
        assertEquals(100.0, residualFatigueScale(listOf(FatigueCurvePoint(0L, 0f, 100f))).max, delta)
        assertEquals(125.0, residualFatigueScale(listOf(FatigueCurvePoint(0L, 0f, 100.1f))).max, delta)
        assertEquals(100.0, residualFatigueScale(emptyList()).max, delta)
    }

    @Test
    fun `heart rate axis keeps its padding and never goes below zero`() {
        val scale = heartRateScale(listOf(0.0 to 105.0, 1.0 to 155.0))
        assertEquals(100.0, scale.min, delta)
        assertEquals(160.0, scale.max, delta)
        assertEquals(0.0, heartRateScale(listOf(0.0 to 3.0)).min, delta)
    }

    @Test
    fun `pace labels fall on readable seconds`() {
        val steady = distanceSeriesScale(listOf(0.0 to 5.2, 1.0 to 5.3), DistanceSeriesKind.PACE)
        assertEquals(listOf("5:00", "5:30"), steady.ticks.map { formatSeriesValue(DistanceSeriesKind.PACE, it) })
    }
}
