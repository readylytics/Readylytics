package app.readylytics.health.feature.sleep

import android.text.format.DateFormat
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.neutralCardColors
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepTrendDay
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.SkeletonCard
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.components.AutoDismissChartSelection
import app.readylytics.health.core.ui.components.ChartDefaults
import app.readylytics.health.core.ui.components.DataPointTooltip
import app.readylytics.health.core.ui.components.DataPointTooltipData
import app.readylytics.health.core.ui.components.InvisibleMarker
import app.readylytics.health.core.ui.components.rememberCountItemPlacer
import app.readylytics.health.core.ui.components.rememberCubicLineCartesianLayer
import app.readylytics.health.core.ui.components.rememberLongPressMarkerController
import app.readylytics.health.core.ui.components.rememberOrdinalRemappedPoints
import app.readylytics.health.core.ui.components.rememberPeriodDateAxis
import app.readylytics.health.core.ui.components.rememberPeriodLabels
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.VicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.VicoZoomState
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR

private val CHART_HEIGHT = 220.dp
private val BAR_THICKNESS = 8.dp

/** The selected range and its points, as shown by the sleep trend chart. */
data class SleepTrendChartData(
    val selectedRange: TimeRange,
    val startOffsetPoints: List<DailyDataPoint>,
    val durationSpanPoints: List<DailyDataPoint>,
    val actualDurationPoints: List<DailyDataPoint>,
    val trendDays: List<SleepTrendDay>,
    val rangeStartMs: Long,
    val scoringZoneId: ZoneId = ZoneId.systemDefault(),
)

@Composable
fun SleepTrendCard(
    chartData: SleepTrendChartData,
    scrollState: VicoScrollState,
    zoomState: VicoZoomState,
    modifier: Modifier = Modifier,
    parentScrollInProgress: () -> Boolean = { false },
    actualDurationSummary: PeriodAverageSummary? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = neutralCardColors(),
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
            Text(
                text = stringResource(R.string.sleep_trend_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(MaterialTheme.spacing.medium))
            SleepTrendChart(
                chartData = chartData,
                scrollState = scrollState,
                zoomState = zoomState,
                parentScrollInProgress = parentScrollInProgress,
            )
            Spacer(Modifier.height(MaterialTheme.spacing.medium))
            SleepTrendChartLegends(
                barColor = MaterialTheme.colorScheme.primary,
                lineColor = MaterialTheme.colorScheme.tertiary,
            )
            actualDurationSummary?.let {
                Spacer(Modifier.height(MaterialTheme.spacing.small))
                SleepTrendSummaryRow(it)
            }
        }
    }
}

@Composable
fun SleepTrendChart(
    chartData: SleepTrendChartData,
    scrollState: VicoScrollState,
    zoomState: VicoZoomState,
    modifier: Modifier = Modifier,
    parentScrollInProgress: () -> Boolean = { false },
) {
    var selectedState by remember(chartData) { mutableStateOf<SleepTrendSelectedState?>(null) }
    AutoDismissChartSelection(scrollState, parentScrollInProgress) { selectedState = null }

    val plot = rememberSleepTrendPlot(chartData)
    if (!plot.hasData) {
        SleepTrendEmptyState(modifier)
        return
    }

    val markerController = rememberLongPressMarkerController()
    Box(modifier = modifier.fillMaxWidth().testTag("SleepTrendChart")) {
        CartesianChartHost(
            chart =
                rememberCartesianChart(
                    rememberSleepWindowLayer(plot.rangeProviders.leftRangeProvider),
                    rememberCubicLineCartesianLayer(
                        lineColor = MaterialTheme.colorScheme.tertiary,
                        rangeProvider = plot.rangeProviders.rightRangeProvider,
                    ),
                    startAxis = rememberBedtimeAxis(),
                    bottomAxis =
                        rememberPeriodDateAxis(
                            remappedPoints = plot.startPoints,
                            periodLabels = plot.periodLabels,
                            rangeStartMs = chartData.rangeStartMs,
                            granularity = chartData.selectedRange.granularity,
                            xAxisRangeDays = plot.xAxisRangeDays,
                            zoneId = chartData.scoringZoneId,
                        ),
                    endAxis = rememberDurationAxis(),
                    marker = InvisibleMarker,
                    markerVisibilityListener =
                        rememberSleepTrendMarkerVisibilityListener(
                            startOffsetPoints = plot.startPoints,
                            durationSpanPoints = plot.spanPoints,
                            actualDurationPoints = plot.actualPoints,
                            trendDays = chartData.trendDays,
                            granularity = chartData.selectedRange.granularity,
                            onStateChanged = { selectedState = it },
                        ),
                    markerController = markerController,
                ),
            modelProducer = plot.modelProducer,
            scrollState = scrollState,
            zoomState = zoomState,
            modifier = Modifier.fillMaxWidth().height(CHART_HEIGHT).then(markerController.scrubGate),
        )
        SleepTrendOverlay(
            selectedState = selectedState,
            barColor = MaterialTheme.colorScheme.primary,
            lineColor = MaterialTheme.colorScheme.tertiary,
            barThicknessDp = BAR_THICKNESS,
            chartHeight = CHART_HEIGHT,
        )
        rememberSleepTrendTooltip(selectedState, chartData, plot.periodLabels)?.let {
            DataPointTooltip(isVisible = true, data = it, onDismissRequest = { selectedState = null })
        }
    }
}

/** Everything the chart draws that depends only on the data, not on the current selection. */
private class SleepTrendPlot(
    val startPoints: List<DailyDataPoint>,
    val spanPoints: List<DailyDataPoint>,
    val actualPoints: List<DailyDataPoint>,
    val xAxisRangeDays: Int,
    val periodLabels: List<String>,
    val rangeProviders: SleepTrendRangeProviders,
    val modelProducer: CartesianChartModelProducer,
) {
    val hasData = (startPoints + spanPoints + actualPoints).any { it.value != null }
}

@Composable
private fun rememberSleepTrendPlot(chartData: SleepTrendChartData): SleepTrendPlot {
    val granularity = chartData.selectedRange.granularity
    val startPoints = rememberOrdinalRemappedPoints(chartData.startOffsetPoints, granularity)
    val spanPoints = rememberOrdinalRemappedPoints(chartData.durationSpanPoints, granularity)
    val actualPoints = rememberOrdinalRemappedPoints(chartData.actualDurationPoints, granularity)
    val xAxisRangeDays =
        if (granularity == TrendGranularity.DAILY) {
            chartData.selectedRange.days
        } else {
            chartData.startOffsetPoints.size
        }
    val periodLabels =
        rememberPeriodLabels(
            points = chartData.startOffsetPoints,
            rangeStartMs = chartData.rangeStartMs,
            granularity = granularity,
            zoneId = chartData.scoringZoneId,
        )
    val rangeProviders = rememberSleepTrendRangeProviders(startPoints, spanPoints, actualPoints, xAxisRangeDays)
    val modelProducer = rememberSleepTrendModelProducer(startPoints, spanPoints, actualPoints)
    return remember(startPoints, spanPoints, actualPoints, xAxisRangeDays, periodLabels, rangeProviders) {
        SleepTrendPlot(
            startPoints = startPoints,
            spanPoints = spanPoints,
            actualPoints = actualPoints,
            xAxisRangeDays = xAxisRangeDays,
            periodLabels = periodLabels,
            rangeProviders = rangeProviders,
            modelProducer = modelProducer,
        )
    }
}

@Composable
private fun rememberSleepTrendTooltip(
    selectedState: SleepTrendSelectedState?,
    chartData: SleepTrendChartData,
    periodLabels: List<String>,
): DataPointTooltipData? {
    val strings =
        SleepTrendTooltipStrings(
            durationFormat = stringResource(R.string.sleep_trend_tooltip_duration_format),
            bedtimeFormat = stringResource(R.string.sleep_trend_tooltip_bedtime_format),
            napsHeading = stringResource(R.string.sleep_trend_tooltip_naps_heading),
            napItemFormat = stringResource(R.string.sleep_trend_tooltip_nap_item_format),
            avgDurationFormat = stringResource(R.string.sleep_trend_tooltip_avg_duration_format),
            avgBedtimeFormat = stringResource(R.string.sleep_trend_tooltip_avg_bedtime_format),
            quarterLabelFormat = stringResource(R.string.sleep_trend_tooltip_quarter_format),
        )
    val context = LocalContext.current
    val clockFormatter = remember(context) { DateFormat.getTimeFormat(context) }
    return remember(selectedState, chartData, strings, clockFormatter, periodLabels) {
        selectedState?.let { state ->
            buildSleepTrendTooltipData(
                selectedState = state,
                rangeStartMs = chartData.rangeStartMs,
                scoringZoneId = chartData.scoringZoneId,
                clockFormatter = clockFormatter,
                strings = strings,
                granularity = chartData.selectedRange.granularity,
                periodLabels = periodLabels,
            )
        }
    }
}

/** Bars from falling asleep to waking up: an invisible bar lifts the visible one to the bedtime. */
@Composable
private fun rememberSleepWindowLayer(rangeProvider: CartesianLayerRangeProvider): ColumnCartesianLayer {
    val offsetBar = rememberLineComponent(fill = Fill(Color.Transparent), thickness = BAR_THICKNESS)
    val windowBar =
        rememberLineComponent(
            fill = Fill(MaterialTheme.colorScheme.primary),
            thickness = BAR_THICKNESS,
            shape = CircleShape,
        )
    return rememberColumnCartesianLayer(
        columnProvider = ColumnCartesianLayer.ColumnProvider.series(offsetBar, windowBar),
        mergeMode = { ColumnCartesianLayer.MergeMode.Stacked },
        rangeProvider = rangeProvider,
        verticalAxisPosition = Axis.Position.Vertical.Start,
    )
}

@Composable
private fun rememberBedtimeAxis(): VerticalAxis<Axis.Position.Vertical.Start> =
    VerticalAxis.rememberStart(
        label = ChartDefaults.labelTextComponent(),
        valueFormatter = remember { CartesianValueFormatter { _, value, _ -> formatSleepTrendHour(value) } },
        guideline = ChartDefaults.guidelineComponent(),
        itemPlacer = rememberCountItemPlacer(5),
    )

@Composable
private fun rememberDurationAxis(): VerticalAxis<Axis.Position.Vertical.End> {
    val hoursFormat = stringResource(CoreUiR.string.sleep_duration_hours_only)
    return VerticalAxis.rememberEnd(
        label = ChartDefaults.labelTextComponent(),
        valueFormatter =
            remember(hoursFormat) {
                CartesianValueFormatter { _, v, _ -> String.format(Locale.getDefault(), hoursFormat, v.roundToInt()) }
            },
        itemPlacer = rememberCountItemPlacer(5),
    )
}

@Composable
private fun SleepTrendEmptyState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().height(CHART_HEIGHT),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(CoreUiR.string.message_no_data_available),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SleepTrendChartLegends(
    barColor: Color,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val barShape = MaterialTheme.shapes.extraSmall
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp, 8.dp).background(barColor, barShape))
            Spacer(Modifier.width(MaterialTheme.spacing.extraSmallMedium))
            Text(
                text = stringResource(R.string.sleep_trend_legend_window),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp, 2.dp).background(lineColor))
            Spacer(Modifier.width(MaterialTheme.spacing.extraSmallMedium))
            Text(
                text = stringResource(R.string.sleep_trend_legend_duration),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SleepTrendSkeleton(modifier: Modifier = Modifier) {
    SkeletonCard(height = 250.dp, modifier = modifier.fillMaxWidth())
}
