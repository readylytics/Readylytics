package app.readylytics.health.feature.vitals.bloodpressure

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.ChartUtils
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.common.rememberPeriodOrdinalLabel
import app.readylytics.health.core.ui.components.AutoDismissChartSelection
import app.readylytics.health.core.ui.components.DataPointTooltip
import app.readylytics.health.core.ui.components.DataPointTooltipData
import app.readylytics.health.core.ui.components.EmptyChartPlaceholder
import app.readylytics.health.core.ui.components.formatTrendTooltipDate
import com.patrykandpatrick.vico.compose.cartesian.VicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.VicoZoomState
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR
import app.readylytics.health.feature.vitals.R as VitalsR

internal val BLOOD_PRESSURE_CHART_HEIGHT = 180.dp

/**
 * Systolic and diastolic trends in two stacked charts, which scroll, zoom and select a day together,
 * above a combined legend.
 */
@Composable
internal fun BloodPressureSplitChart(
    systolicPoints: List<DailyDataPoint>,
    diastolicPoints: List<DailyDataPoint>,
    period: BloodPressurePeriod,
    scrollState: VicoScrollState,
    zoomState: VicoZoomState,
    modifier: Modifier = Modifier,
    parentScrollInProgress: () -> Boolean = { false },
) {
    var selection by remember(period.days) { mutableStateOf<BloodPressureSelection?>(null) }
    AutoDismissChartSelection(scrollState, parentScrollInProgress) { selection = null }

    if (systolicPoints.none { it.value != null } && diastolicPoints.none { it.value != null }) {
        EmptyChartPlaceholder(modifier = modifier)
        return
    }

    val charts =
        listOf(
            BloodPressureSeries.SYSTOLIC to systolicPoints,
            BloodPressureSeries.DIASTOLIC to diastolicPoints,
        )
    Box(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            charts.forEach { (series, points) ->
                SingleBloodPressureChart(
                    series = series,
                    points = points,
                    period = period,
                    selection = selection,
                    onSelect = { selection = it },
                    scrollState = scrollState,
                    zoomState = zoomState,
                    modifier = Modifier.height(BLOOD_PRESSURE_CHART_HEIGHT),
                )
            }
            Spacer(Modifier.height(MaterialTheme.spacing.smallMedium))
            BloodPressureLegend()
        }

        selection?.let {
            DataPointTooltip(
                isVisible = true,
                data = bloodPressureTooltip(it, systolicPoints, diastolicPoints, period),
                onDismissRequest = { selection = null },
            )
        }
    }
}

@Composable
private fun bloodPressureTooltip(
    selection: BloodPressureSelection,
    systolicPoints: List<DailyDataPoint>,
    diastolicPoints: List<DailyDataPoint>,
    period: BloodPressurePeriod,
): DataPointTooltipData {
    fun List<DailyDataPoint>.selectedValue(): Int? =
        firstOrNull { it.dayOffset == selection.dayOffset }?.value?.roundToInt()

    return DataPointTooltipData(
        valueText = bloodPressureText(systolicPoints.selectedValue(), diastolicPoints.selectedValue()),
        dateText =
            formatTrendTooltipDate(
                period.granularity,
                ChartUtils.dayOffsetToLocalDate(selection.dayOffset, period.startMs, LocalScoringZone.current),
                rememberPeriodOrdinalLabel(period.granularity),
                stringResource(CoreUiR.string.tooltip_week_range),
            ),
        offset = IntOffset(selection.canvasX.toInt(), selection.canvasY.toInt()),
    )
}

@Composable
private fun bloodPressureText(
    systolic: Int?,
    diastolic: Int?,
): String =
    when {
        systolic != null && diastolic != null ->
            stringResource(VitalsR.string.bp_history_subtitle_format, systolic, diastolic)
        systolic != null -> stringResource(VitalsR.string.bp_tooltip_systolic_only, systolic)
        diastolic != null -> stringResource(VitalsR.string.bp_tooltip_diastolic_only, diastolic)
        else -> stringResource(CoreUiR.string.metric_value_unavailable)
    }

@Composable
private fun BloodPressureLegend() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.medium),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large),
    ) {
        BloodPressureSeries.entries.forEach { series ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            ) {
                Box(Modifier.size(width = 12.dp, height = 2.dp).background(series.color()))
                Text(
                    text = stringResource(series.labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = series.color(),
                )
            }
        }
    }
}
