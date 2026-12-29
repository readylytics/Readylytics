package app.readylytics.health.core.scoring.domain.calculation

import org.junit.Test
import kotlin.test.assertEquals

class HealthMetricsCalculatorTest {
    @Test
    fun `bmi divides weight by squared height in metres`() {
        assertEquals(24.69f, HealthMetricsCalculator.calculateBmi(weightKg = 80f, heightCm = 180f), 0.01f)
    }

    @Test
    fun `lean mass removes the fat share`() {
        assertEquals(64f, HealthMetricsCalculator.calculateLeanMassKg(weightKg = 80f, bodyFatPercent = 20f), 0.001f)
    }

    @Test
    fun `lean mass equals body weight without fat and zero when all fat`() {
        assertEquals(80f, HealthMetricsCalculator.calculateLeanMassKg(weightKg = 80f, bodyFatPercent = 0f))
        assertEquals(0f, HealthMetricsCalculator.calculateLeanMassKg(weightKg = 80f, bodyFatPercent = 100f))
    }
}
