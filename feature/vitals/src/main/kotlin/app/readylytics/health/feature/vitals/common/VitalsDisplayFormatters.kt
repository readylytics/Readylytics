package app.readylytics.health.feature.vitals.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.model.MetricStatus
import java.text.NumberFormat
import app.readylytics.health.core.ui.R as CoreUiR

/**
 * Formatting helpers for vital signs display values and labels.
 */
object VitalsDisplayFormatters {
    /**
     * Format a metric value with NumberFormat.getNumberInstance() to add locale-aware grouping.
     */
    fun formatNumber(value: Int): String = NumberFormat.getNumberInstance().format(value)

    /**
     * Format optional metric values as formatted string or "--" fallback.
     */
    fun formatNumberOrDash(value: Int?): String = value?.let { formatNumber(it) } ?: "--"
}

/**
 * Get the string resource ID for a metric status label.
 */
internal fun metricStatusLabelRes(status: MetricStatus): Int =
    when (status) {
        MetricStatus.OPTIMAL -> CoreUiR.string.metric_status_optimal
        MetricStatus.NEUTRAL -> CoreUiR.string.metric_status_neutral
        MetricStatus.WARNING -> CoreUiR.string.metric_status_warning
        MetricStatus.POOR -> CoreUiR.string.metric_status_poor
        MetricStatus.NO_DATA, MetricStatus.CALIBRATING -> CoreUiR.string.metric_status_calibrating
    }

/**
 * Format a duration in milliseconds to minutes for display.
 */
fun formatDurationToMinutes(durationMs: Long): Int = (durationMs / 60_000L).toInt()

/**
 * Format a blood pressure delta value with direction indicator.
 */
@Composable
fun formatBloodPressureDelta(diff: Int): String =
    when {
        diff > 0 ->
            stringResource(CoreUiR.string.delta_up_with_unit, diff, stringResource(CoreUiR.string.unit_mmHg))
        diff < 0 ->
            stringResource(
                CoreUiR.string.delta_down_with_unit,
                kotlin.math.abs(diff),
                stringResource(CoreUiR.string.unit_mmHg),
            )
        else -> stringResource(CoreUiR.string.delta_no_change)
    }

/**
 * Helper to compute blood pressure delta or null if baseline is missing.
 */
fun computeBloodPressureDelta(
    current: Int?,
    baseline: Int,
): Int? = current?.let { it - baseline }
