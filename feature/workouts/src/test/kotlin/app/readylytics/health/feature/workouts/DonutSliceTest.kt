package app.readylytics.health.feature.workouts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DonutSliceTest {
    @Test
    fun `slices and gaps fill the circle in proportion`() {
        val slices = donutSlices(listOf(75f, 25f), gapDegrees = 20f)

        assertEquals(240f, slices[0].sweepAngle, TOLERANCE)
        assertEquals(80f, slices[1].sweepAngle, TOLERANCE)
        assertEquals(slices[0].startAngle + slices[0].sweepAngle + 20f, slices[1].startAngle, TOLERANCE)
        assertEquals(360f, slices.sumOf { it.sweepAngle.toDouble() + 20.0 }.toFloat(), TOLERANCE)
    }

    @Test
    fun `tiny slice keeps a positive sweep`() {
        assertTrue(donutSlices(listOf(99.5f, 0.5f), gapDegrees = 20f).last().sweepAngle > 0f)
    }

    @Test
    fun `single activity is a closed ring`() {
        assertEquals(listOf(DonutSlice(-90f, 360f)), donutSlices(listOf(100f), gapDegrees = 20f))
    }

    @Test
    fun `no shares give no slices`() {
        assertEquals(emptyList<DonutSlice>(), donutSlices(emptyList(), gapDegrees = 20f))
        assertEquals(emptyList<DonutSlice>(), donutSlices(listOf(0f, 0f), gapDegrees = 20f))
    }

    @Test
    fun `gaps wider than the circle never give a negative sweep`() {
        assertTrue(donutSlices(List(5) { 20f }, gapDegrees = 90f).all { it.sweepAngle == 0f })
    }

    private companion object {
        const val TOLERANCE = 0.001f
    }
}
