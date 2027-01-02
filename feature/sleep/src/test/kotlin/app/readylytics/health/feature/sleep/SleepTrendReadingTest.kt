package app.readylytics.health.feature.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTrendReadingTest {
    private fun reading(
        asleepAt: Float,
        windowHours: Float,
        hoursAsleep: Float = windowHours,
    ) = SleepTrendReading(dayOffset = 0, asleepAt = asleepAt, windowHours = windowHours, hoursAsleep = hoursAsleep)

    @Test
    fun `window axis surrounds all nights with ticks on full hours`() {
        val scale = sleepWindowScale(listOf(reading(10.5f, 8f), reading(13f, 7f)))

        assertTrue(scale.toString(), scale.min < 10.5 && scale.max > 20.0)
        assertEquals(listOf(12.0, 15.0, 18.0), scale.ticks)
    }

    @Test
    fun `duration axis surrounds the time asleep`() {
        val scale = sleepDurationScale(listOf(reading(11f, 8f, 7.4f), reading(11f, 7f, 5.9f)))

        assertTrue(scale.toString(), scale.min < 5.9 && scale.max > 7.4)
    }
}
