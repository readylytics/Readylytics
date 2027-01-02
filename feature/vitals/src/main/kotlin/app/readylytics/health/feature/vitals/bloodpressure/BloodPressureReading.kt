package app.readylytics.health.feature.vitals.bloodpressure

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.model.BloodPressureStatus
import app.readylytics.health.core.model.domain.service.HealthMetricsService
import app.readylytics.health.core.ui.common.DailyDataPoint
import kotlin.math.roundToInt

/** Blood pressure of one day, or the average of a longer period, at [dayOffset] of the shown range. */
@Immutable
data class BloodPressureReading(
    val dayOffset: Int,
    val systolic: Int,
    val diastolic: Int,
    val status: BloodPressureStatus,
)

/** Every measurement has both values, so the two series always cover the same days. */
internal fun bloodPressureReadings(
    systolic: List<DailyDataPoint>,
    diastolic: List<DailyDataPoint>,
    service: HealthMetricsService,
): List<BloodPressureReading> {
    val diastolicByDay = diastolic.associate { it.dayOffset to it.value }
    return systolic.mapNotNull { point ->
        val upper = point.value?.roundToInt() ?: return@mapNotNull null
        val lower = diastolicByDay[point.dayOffset]?.roundToInt() ?: return@mapNotNull null
        BloodPressureReading(point.dayOffset, upper, lower, service.assessBloodPressure(upper, lower))
    }
}
