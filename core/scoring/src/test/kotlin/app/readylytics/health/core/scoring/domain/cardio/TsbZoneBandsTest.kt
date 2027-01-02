package app.readylytics.health.core.scoring.domain.cardio

import app.readylytics.health.core.model.domain.cardio.TsbZone
import app.readylytics.health.core.model.domain.model.HealthZone
import app.readylytics.health.core.model.domain.model.zoneOf
import org.junit.Assert.assertEquals
import org.junit.Test

class TsbZoneBandsTest {
    @Test
    fun `bands agree with the zones at every limit`() {
        listOf(-30.1f, -30f, -10.1f, -10f, 4.9f, 5f, 25f, 25.1f).forEach { tsb ->
            val expected =
                when (TrainingStressBalanceCalculator.zoneOf(tsb)) {
                    TsbZone.VERY_FRESH_OR_TRANSITION, TsbZone.FRESH_PEAKED -> HealthZone.NEUTRAL
                    TsbZone.OPTIMAL_PRODUCTIVE -> HealthZone.OPTIMAL
                    TsbZone.FATIGUED_OVERLOAD -> HealthZone.WARNING
                    TsbZone.HIGH_RISK_OVERREACHED -> HealthZone.CRITICAL
                }
            assertEquals("tsb=$tsb", expected, TsbZoneBands.zoneOf(tsb))
        }
    }
}
