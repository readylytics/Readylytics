package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendGeometryTest {
    private val size = Size(70f, 30f)

    private fun geometry(trend: UniversalMetricHistory) = trendGeometry(trend, size, inset = 5f)

    @Test
    fun `values span the chart height with the last day on the right`() {
        val result = geometry(UniversalMetricHistory(listOf(1f, 2f, 3f)))

        assertEquals(listOf(listOf(Offset(5f, 25f), Offset(35f, 15f), Offset(65f, 5f))), result.runs)
        assertEquals(Offset(65f, 5f), result.selectedDay)
    }

    @Test
    fun `a missing day splits the line and a missing selected day has no dot`() {
        val result = geometry(UniversalMetricHistory(listOf(1f, null, 1f, null)))

        assertEquals(2, result.runs.size)
        assertNull(result.selectedDay)
    }

    @Test
    fun `a flat series is centred`() {
        val result = geometry(UniversalMetricHistory(listOf(4f, 4f)))

        assertEquals(listOf(15f, 15f), result.runs.single().map { it.y })
    }

    @Test
    fun `minimum span keeps small noise small`() {
        val result = geometry(UniversalMetricHistory(listOf(50f, 51f), minimumSpan = 10f))

        assertEquals(listOf(16f, 14f), result.runs.single().map { it.y })
    }

    @Test
    fun `a reference outside the data range stays inside the chart`() {
        val result = geometry(UniversalMetricHistory(listOf(1f, 2f), reference = listOf(3f, 3f)))

        assertEquals(listOf(5f, 5f, 5f, 5f), result.reference.map { it.y })
    }

    @Test
    fun `a moving reference follows each day and runs to both edges`() {
        val result = geometry(UniversalMetricHistory(listOf(1f, 3f, 2f), reference = listOf(1f, null, 3f)))

        assertEquals(listOf(Offset(0f, 25f), Offset(5f, 25f), Offset(65f, 5f), Offset(70f, 5f)), result.reference)
    }

    @Test
    fun `a line needs two days with data`() {
        assertFalse(UniversalMetricHistory(listOf(null, 1f)).canDrawLine)
        assertTrue(UniversalMetricHistory(listOf(1f, null, 2f)).canDrawLine)
        assertTrue(geometry(UniversalMetricHistory(emptyList())).runs.isEmpty())
    }
}
