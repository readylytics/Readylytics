package app.readylytics.health.core.ui.components

import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals

class TrendValueFormatTest {
    private val defaultLocale = Locale.getDefault()

    @Before
    fun useEnglish() = Locale.setDefault(Locale.US)

    @After
    fun restoreLocale() = Locale.setDefault(defaultLocale)

    @Test
    fun `numbers use the metric's precision and group thousands`() {
        assertEquals("10,432", TrendValueFormat("steps").number(10432f))
        assertEquals("36.6", TrendValueFormat("°C", decimalPlaces = 1).number(36.62f))
    }

    @Test
    fun `signed metrics show their sign, except at zero`() {
        val format = TrendValueFormat("TSB", isSigned = true)
        assertEquals("+5", format.number(5f))
        assertEquals("\u221212", format.number(-12f))
        assertEquals("0", format.number(-0.4f))
    }

    @Test
    fun `difference shows its direction`() {
        val format = TrendValueFormat("ms")
        assertEquals("+2", format.signedDifference(29f, 27f))
        assertEquals("\u22124", format.signedDifference(24f, 28f))
        assertEquals("\u00B10", format.signedDifference(27f, 27f))
    }

    @Test
    fun `difference adds up with the rounded values on screen`() {
        // 27.4 and 24.6 read as 27 and 25.
        assertEquals("+2", TrendValueFormat("ms").signedDifference(27.4f, 24.6f))
        assertEquals("+0.1", TrendValueFormat("kg", decimalPlaces = 1).signedDifference(80.15f, 80.1f))
    }
}
