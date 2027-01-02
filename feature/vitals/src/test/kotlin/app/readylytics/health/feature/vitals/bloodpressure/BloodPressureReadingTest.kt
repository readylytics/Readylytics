package app.readylytics.health.feature.vitals.bloodpressure

import app.readylytics.health.core.model.domain.model.BloodPressureStatus
import app.readylytics.health.core.model.domain.service.HealthMetricsService
import app.readylytics.health.core.ui.common.DailyDataPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BloodPressureReadingTest {
    private fun reading(
        systolic: Int,
        diastolic: Int,
    ) = BloodPressureReading(0, systolic, diastolic, BloodPressureStatus.Optimal)

    @Test
    fun `both values of a day are paired and judged together`() {
        val readings =
            bloodPressureReadings(
                systolic = listOf(DailyDataPoint(0, 127f), DailyDataPoint(1, null), DailyDataPoint(2, 118f)),
                diastolic = listOf(DailyDataPoint(0, 70f), DailyDataPoint(1, null), DailyDataPoint(2, 95f)),
                service = HealthMetricsService(),
            )

        assertEquals(
            listOf(
                BloodPressureReading(0, 127, 70, BloodPressureStatus.Neutral),
                BloodPressureReading(2, 118, 95, BloodPressureStatus.HypertensionStage1),
            ),
            readings,
        )
    }

    @Test
    fun `scale always includes both normal limits`() {
        val low = bloodPressureScale(listOf(reading(95, 60)))
        assertTrue(low.toString(), low.min < 60 && low.max > 120)
        val high = bloodPressureScale(listOf(reading(165, 105)))
        assertTrue(high.toString(), high.min < 80 && high.max > 165)
    }
}
