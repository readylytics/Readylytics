package app.readylytics.health.feature.vitals.bloodpressure

import org.junit.Assert.assertEquals
import org.junit.Test

class BloodPressureAxisRangeTest {
    @Test
    fun `range leaves room around the readings`() {
        assertEquals(105.0..145.0, bloodPressureAxisRange(listOf(120f, 115f, 135f)))
    }

    @Test
    fun `range stays within plausible values`() {
        assertEquals(30.0..220.0, bloodPressureAxisRange(listOf(32f, 218f)))
    }

    @Test
    fun `single reading still gives a range`() {
        assertEquals(110.0..130.0, bloodPressureAxisRange(listOf(120f)))
    }
}
