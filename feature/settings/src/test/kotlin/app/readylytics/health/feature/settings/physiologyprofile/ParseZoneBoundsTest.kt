package app.readylytics.health.feature.settings.physiologyprofile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParseZoneBoundsTest {
    @Test
    fun `rising limits up to the maximum heart rate are valid`() {
        assertEquals(listOf(100, 120, 140, 160, 190), parse("100", "120", "140", "160", "190"))
    }

    @Test
    fun `lowest allowed limit is one`() {
        assertEquals(listOf(1, 2, 3, 4, 5), parse("1", "2", "3", "4", "5"))
        assertNull(parse("0", "2", "3", "4", "5"))
    }

    @Test
    fun `limit above the maximum heart rate is invalid`() {
        assertNull(parse("100", "120", "140", "160", "191"))
    }

    @Test
    fun `equal or falling limits are invalid`() {
        assertNull(parse("100", "120", "120", "160", "180"))
        assertNull(parse("100", "130", "120", "160", "180"))
    }

    @Test
    fun `empty or non-numeric limit is invalid`() {
        assertNull(parse("100", "", "140", "160", "180"))
        assertNull(parse("100", "12a", "140", "160", "180"))
    }

    private fun parse(vararg bounds: String): List<Int>? = parseZoneBounds(bounds.toList(), MAX_HR)

    private companion object {
        const val MAX_HR = 190
    }
}
