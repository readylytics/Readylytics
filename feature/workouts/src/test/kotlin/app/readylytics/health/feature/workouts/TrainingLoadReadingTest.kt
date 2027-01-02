package app.readylytics.health.feature.workouts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingLoadReadingTest {
    @Test
    fun `strain axis always shows the optimal range`() {
        val scale = strainRatioScale(listOf(1.9f, 2.56f))

        assertTrue(scale.toString(), scale.min < StrainRatioOptimalRange.lowerBound && scale.max > 2.56)
    }

    @Test
    fun `strain axis works without any ratio`() {
        val scale = strainRatioScale(emptyList())

        assertTrue(scale.toString(), scale.min < 0.8 && scale.max > 1.3)
    }

    @Test
    fun `trimp axis starts at zero and keeps light weeks short`() {
        assertEquals(0.0, trimpScale(listOf(14f, 122f)).min, 0.0)
        assertTrue(trimpScale(listOf(14f, 122f)).max >= 122.0)
        assertTrue(trimpScale(listOf(4f)).max >= 50.0)
        assertTrue(trimpScale(emptyList()).max >= 50.0)
    }
}
