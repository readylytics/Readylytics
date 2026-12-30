package app.readylytics.health.core.model.domain.validation

import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import org.junit.Assert.assertEquals
import org.junit.Test

class RestingHrWindowRuleTest {
    private fun isValid(
        before: Int,
        after: Int,
    ) = SettingsValidators.RESTING_HR_WINDOW_RULE.validate(RestingHrWindow(before, after)) == ValidationResult.Valid

    @Test
    fun `accepts both ends of each range`() {
        assertEquals(true, isValid(60, 30))
        assertEquals(true, isValid(0, 10))
        assertEquals(true, isValid(10, 0))
    }

    @Test
    fun `rejects values outside the range or off the 5-minute grid`() {
        assertEquals(false, isValid(65, 10))
        assertEquals(false, isValid(30, 35))
        assertEquals(false, isValid(-5, 30))
        assertEquals(false, isValid(32, 10))
        assertEquals(false, isValid(30, 11))
    }

    @Test
    fun `rejects a window shorter than 10 minutes in total`() {
        assertEquals(false, isValid(0, 0))
        assertEquals(false, isValid(5, 0))
        assertEquals(true, isValid(5, 5))
    }

    @Test
    fun `stored values fall back to the default as a pair`() {
        assertEquals(RestingHrWindow.DEFAULT, RestingHrWindow.of(null, 20))
        assertEquals(RestingHrWindow.DEFAULT, RestingHrWindow.of(20, null))
        assertEquals(RestingHrWindow.DEFAULT, RestingHrWindow.of(0, 5))
        assertEquals(RestingHrWindow(0, 20), RestingHrWindow.of(0, 20))
    }
}
