package app.readylytics.health.core.ui.components

import androidx.compose.ui.geometry.Rect
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlotGeometryTest {
    private val bounds = Rect(left = 40f, top = 0f, right = 340f, bottom = 100f)

    private fun geometry(
        firstValueX: Float,
        spacing: Float,
    ) = PlotGeometry(
        bounds,
        PlotGeometry.XAxis(minX = 0.0, step = 1.0, firstValueX, spacing),
        minY = 50.0,
        maxY = 150.0,
    )

    @Test
    fun `x starts behind the padding and follows the spacing between values`() {
        val geometry = geometry(firstValueX = 60f, spacing = 40f)
        assertEquals(60f, geometry.x(0.0))
        assertEquals(300f, geometry.x(6.0))
    }

    @Test
    fun `x runs from right to left with a negative spacing`() {
        val geometry = geometry(firstValueX = 320f, spacing = -40f)
        assertEquals(80f, geometry.x(6.0))
    }

    @Test
    fun `y grows upwards and stays inside the plot`() {
        val geometry = geometry(firstValueX = 60f, spacing = 40f)
        assertEquals(100f, geometry.y(50.0))
        assertEquals(50f, geometry.y(100.0))
        assertEquals(0f, geometry.y(Double.POSITIVE_INFINITY))
        assertEquals(100f, geometry.y(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun `values outside the scale are reported as not shown`() {
        val geometry = geometry(firstValueX = 60f, spacing = 40f)
        assertTrue(geometry.showsY(80.0))
        assertFalse(geometry.showsY(40.0))
    }
}
