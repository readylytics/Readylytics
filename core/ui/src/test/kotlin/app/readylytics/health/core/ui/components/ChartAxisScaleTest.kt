package app.readylytics.health.core.ui.components

import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChartAxisScaleTest {
    @Test
    fun `values and nearby companions have free space around them`() {
        val scale = trendAxisScale(listOf(24f, 31f), companions = listOf(22.0))
        assertTrue(scale.min < 21.0 && scale.max > 32.0, "$scale")
        assertEquals(listOf(25.0, 30.0), scale.ticks)
    }

    @Test
    fun `a far away companion does not flatten the values`() {
        val scale = trendAxisScale(listOf(60f, 62f), companions = listOf(0.0, 59.0))
        assertTrue(scale.min >= 50.0, "min was ${scale.min}")
    }

    @Test
    fun `identical values get a tenth of their size as height`() {
        val scale = trendAxisScale(listOf(60f, 60f))
        assertTrue(scale.max - scale.min in 6.0..8.0, "$scale")
        assertTrue(60.0 in scale.min..scale.max)
    }

    @Test
    fun `a metric with a narrow typical spread is shown at that scale`() {
        val scale = trendAxisScale(listOf(36.5f, 36.6f), typicalSpread = 1.0, decimalPlaces = 1)
        assertTrue(scale.max - scale.min in 1.0..1.5, "$scale")
    }

    @Test
    fun `small steps keep exact decimals`() {
        val scale = trendAxisScale(listOf(36.3f, 36.7f), decimalPlaces = 1)
        assertEquals(scale.ticks.map { "%.1f".format(Locale.ROOT, it).toDouble() }, scale.ticks)
    }

    @Test
    fun `ticks never need more decimals than are shown`() {
        val scale = roundScale(50.0, 51.0, decimalPlaces = 0)
        assertEquals(listOf(50.0, 51.0), scale.ticks)
    }

    @Test
    fun `always shown values are part of the scale`() {
        val scale = trendAxisScale(listOf(97f), alwaysShown = 90.0..100.0)
        assertTrue(scale.min <= 90.0 && scale.max >= 100.0, "$scale")
        assertEquals(listOf(90.0, 95.0, 100.0), scale.ticks)
    }

    @Test
    fun `missing values fall back to what is always shown`() {
        val scale = trendAxisScale(emptyList(), alwaysShown = 0.0..1.5, decimalPlaces = 1)
        assertTrue(scale.min <= 0.0 && scale.max >= 1.5, "$scale")
    }

    @Test
    fun `negative values are supported and there are never more than four ticks`() {
        for (low in -60..40 step 7) {
            for (span in 1..150 step 13) {
                val scale = roundScale(low.toDouble(), (low + span).toDouble())
                assertTrue(scale.min <= low && scale.max >= low + span, "$low +$span gave $scale")
                assertTrue(scale.ticks.size in 2..4, "$low +$span gave $scale")
            }
        }
    }

    @Test
    fun `an exact scale keeps its ends and puts round ticks inside`() {
        assertEquals(ChartAxisScale(58.0, 153.0, listOf(75.0, 100.0, 125.0, 150.0)), exactScale(58.0, 153.0))
        assertEquals(listOf(60.0, 80.0, 100.0, 120.0), exactScale(58.0, 135.0).ticks)
    }
}
