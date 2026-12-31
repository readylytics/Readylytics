package app.readylytics.health.feature.vitals.bloodpressure

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.feature.vitals.R

/** The two blood pressure readings. [reference] is the value their charts draw a line at. */
internal enum class BloodPressureSeries(
    @StringRes val labelRes: Int,
    val reference: Double,
) {
    SYSTOLIC(R.string.label_systolic, reference = 120.0),
    DIASTOLIC(R.string.label_diastolic, reference = 80.0),
}

/** The one colour for each series, shared by the charts, their legend and the averages. */
@Composable
internal fun BloodPressureSeries.color(): Color =
    when (this) {
        BloodPressureSeries.SYSTOLIC -> MaterialTheme.colorScheme.primary
        BloodPressureSeries.DIASTOLIC -> MaterialTheme.colorScheme.tertiary
    }

/** The days both charts cover. */
internal data class BloodPressurePeriod(
    val startMs: Long,
    val days: Int,
    val granularity: TrendGranularity,
)

/** The day selected in either chart, at [canvasX] and [canvasY] in that chart. */
internal data class BloodPressureSelection(
    val dayOffset: Int,
    val canvasX: Float,
    val canvasY: Float,
)
