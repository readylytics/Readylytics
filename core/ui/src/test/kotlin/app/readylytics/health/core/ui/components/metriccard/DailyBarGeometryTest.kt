package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyBarGeometryTest {
    private val size = Size(width = 100f, height = 100f)

    private fun geometry(history: UniversalMetricHistory) =
        dailyBarGeometry(history, size, maxBarWidth = 20f, minFillHeight = 4f)

    private fun UniversalMetricHistory.fillHeights() = geometry(this).fills.map { it?.height }

    @Test
    fun `bars from zero are proportional to their value`() {
        assertEquals(listOf(50f, 100f), UniversalMetricHistory(listOf(5f, 10f)).fillHeights())
    }

    @Test
    fun `a goal above every value keeps the bars below its line`() {
        val result = geometry(UniversalMetricHistory(listOf(5f), reference = 10f))

        assertEquals(0f, result.referenceY)
        assertEquals(50f, result.fills.single()?.top)
    }

    @Test
    fun `a missing day has no fill but a zero keeps a sliver`() {
        assertEquals(listOf(null, 4f, 100f), UniversalMetricHistory(listOf(null, 0f, 8f)).fillHeights())
    }

    @Test
    fun `negative values hang below the zero line`() {
        val fills = geometry(UniversalMetricHistory(listOf(10f, -10f))).fills

        assertEquals(0f to 50f, fills[0]?.let { it.top to it.bottom })
        assertEquals(50f to 100f, fills[1]?.let { it.top to it.bottom })
    }

    @Test
    fun `a data range scale keeps the lowest day visible`() {
        val history = UniversalMetricHistory(listOf(74f, 75f), scale = HistoryScale.DATA_RANGE)

        assertEquals(listOf(20f, 100f), history.fillHeights())
    }

    @Test
    fun `pills are centred in equal slots and capped in width`() {
        val tracks = geometry(UniversalMetricHistory(listOf(1f, 1f))).tracks

        assertEquals(listOf(15f to 35f, 65f to 85f), tracks.map { it.left to it.right })
    }

    @Test
    fun `without any data there are only empty tracks`() {
        val result = geometry(UniversalMetricHistory(listOf(null, null)))

        assertEquals(2, result.tracks.size)
        assertEquals(listOf(null, null), result.fills)
        assertNull(result.referenceY)
    }
}
