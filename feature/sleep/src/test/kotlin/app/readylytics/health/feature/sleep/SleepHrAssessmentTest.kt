package app.readylytics.health.feature.sleep

import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.MetricStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class SleepHrAssessmentTest {
    private val date = LocalDate.of(2026, 6, 11)

    private fun assess(metrics: DailyMetrics?) =
        SleepUiState(
            selectedDate = date,
            latestMetrics = metrics,
            rhrOptimalThreshold = 1.0f,
            rhrWarningThreshold = 1.1f,
        ).assessSleepingHr()

    @Test
    fun `compares the sleeping HR with its own baseline, not with the resting HR`() {
        val assessment =
            assess(
                DailyMetrics(
                    date = date,
                    restingHeartRateRounded = 70,
                    rhrBaselineRounded = 58,
                    sleepingHeartRateRounded = 48,
                    sleepingHrBaselineRounded = 50,
                ),
            )

        assertEquals(48, assessment.value)
        assertEquals(-2, assessment.delta)
        assertEquals(MetricStatus.OPTIMAL, assessment.status)
    }

    @Test
    fun `shows a value without a delta while the baseline is still forming`() {
        val assessment = assess(DailyMetrics(date = date, sleepingHeartRateRounded = 48, rhrBaselineRounded = 58))

        assertEquals(48, assessment.value)
        assertNull(assessment.delta)
    }

    @Test
    fun `has no value without data`() {
        assertNull(assess(null).value)
        assertNull(assess(DailyMetrics(date = date, restingHeartRateRounded = 58)).value)
    }
}
