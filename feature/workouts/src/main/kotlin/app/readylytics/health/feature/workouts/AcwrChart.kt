package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.neutralCardColors
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.display.MetricFormatter
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.components.AutoDismissChartSelection
import app.readylytics.health.core.ui.components.ChartDefaults
import app.readylytics.health.core.ui.components.DataPointTooltip
import app.readylytics.health.core.ui.components.rememberBoundsTrackingMarker
import app.readylytics.health.core.ui.components.rememberCountItemPlacer
import app.readylytics.health.core.ui.components.rememberCubicLineCartesianLayer
import app.readylytics.health.core.ui.components.rememberLongPressMarkerController
import app.readylytics.health.core.ui.components.rememberOrdinalRemappedPoints
import app.readylytics.health.core.ui.components.rememberPeriodDateAxis
import app.readylytics.health.core.ui.components.rememberPeriodLabels
import app.readylytics.health.core.ui.components.rememberRoundedColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.VicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.VicoZoomState
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart

private val CHART_HEIGHT = 220.dp

@Composable
internal fun AcwrChartCard(
    chartData: AcwrChartData,
    onMetricSelected: (TrainingLoadMetric) -> Unit,
    scrollState: VicoScrollState,
    zoomState: VicoZoomState,
    modifier: Modifier = Modifier,
    parentScrollInProgress: () -> Boolean = { false },
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = neutralCardColors(),
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
            Text(
                text = stringResource(R.string.acwr_training_load),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(MaterialTheme.spacing.small))
            TrainingLoadMetricToggle(
                selectedMetric = chartData.selectedMetric,
                onMetricSelected = onMetricSelected,
            )
            Spacer(Modifier.height(MaterialTheme.spacing.medium))
            AcwrChartContent(
                chartData = chartData,
                scrollState = scrollState,
                zoomState = zoomState,
                parentScrollInProgress = parentScrollInProgress,
                trimpColor = MaterialTheme.colorScheme.primary,
                ratioColor = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
}

@Composable
private fun AcwrChartContent(
    chartData: AcwrChartData,
    scrollState: VicoScrollState,
    zoomState: VicoZoomState,
    parentScrollInProgress: () -> Boolean,
    trimpColor: Color,
    ratioColor: Color,
) {
    when (chartData.selectedMetric) {
        TrainingLoadMetric.ACWR -> {
            if (chartData.trimpPoints.isEmpty() && chartData.ratioPoints.isEmpty()) {
                EmptyAcwrChartPlaceholder()
            } else {
                AcwrChart(
                    chartData = chartData,
                    scrollState = scrollState,
                    zoomState = zoomState,
                    parentScrollInProgress = parentScrollInProgress,
                )
            }
            Spacer(Modifier.height(MaterialTheme.spacing.small))
            AcwrChartLegends(trimpColor = trimpColor, ratioColor = ratioColor)
        }
        TrainingLoadMetric.TSB -> {
            if (chartData.tsbPoints.none { it.value != null }) {
                EmptyAcwrChartPlaceholder()
            } else {
                TsbChart(
                    tsbPoints = chartData.tsbPoints,
                    rangeStartMs = chartData.rangeStartMs,
                    rangeDays = chartData.rangeDays,
                    scrollState = scrollState,
                    zoomState = zoomState,
                    granularity = chartData.granularity,
                    parentScrollInProgress = parentScrollInProgress,
                )
            }
            Spacer(Modifier.height(MaterialTheme.spacing.small))
            TsbChartLegend()
        }
    }
}

/** Everything the ACWR chart draws that depends only on the data, not on the current selection. */
private class AcwrPlot(
    val trimpPoints: List<DailyDataPoint>,
    val ratioPoints: List<DailyDataPoint>,
    val periodLabels: List<String>,
    val rangeProviders: AcwrChartRangeProviders,
    val bottomAxis: HorizontalAxis<Axis.Position.Horizontal.Bottom>,
) {
    val hasData = trimpPoints.any { it.value != null } || ratioPoints.any { it.value != null }
}

@Composable
private fun rememberAcwrPlot(chartData: AcwrChartData): AcwrPlot {
    val granularity = chartData.granularity
    val rangeStartMs = chartData.rangeStartMs
    val trimpPoints = rememberOrdinalRemappedPoints(chartData.trimpPoints, granularity)
    val ratioPoints = rememberOrdinalRemappedPoints(chartData.ratioPoints, granularity)
    val periodLabels = rememberPeriodLabels(chartData.trimpPoints, rangeStartMs, granularity)
    val xAxisRangeDays =
        if (granularity == TrendGranularity.DAILY) chartData.rangeDays else chartData.trimpPoints.size
    return AcwrPlot(
        trimpPoints = trimpPoints,
        ratioPoints = ratioPoints,
        periodLabels = periodLabels,
        rangeProviders = rememberAcwrRangeProviders(trimpPoints, ratioPoints, xAxisRangeDays),
        bottomAxis =
            rememberPeriodDateAxis(
                remappedPoints = trimpPoints,
                periodLabels = periodLabels,
                rangeStartMs = rangeStartMs,
                granularity = granularity,
                xAxisRangeDays = xAxisRangeDays,
            ),
    )
}

@Composable
private fun rememberTrimpAxis(): VerticalAxis<Axis.Position.Vertical.Start> {
    val title = stringResource(R.string.workout_metric_trimp)
    return VerticalAxis.rememberStart(
        label = ChartDefaults.labelTextComponent(),
        valueFormatter =
            remember {
                CartesianValueFormatter { _, value, _ -> MetricFormatter.roundTrimp(value.toFloat()).toString() }
            },
        titleComponent = ChartDefaults.axisLabelTextComponent(),
        title = { title },
        itemPlacer = rememberCountItemPlacer(5),
        guideline = ChartDefaults.guidelineComponent(),
    )
}

@Composable
private fun rememberRatioAxis(): VerticalAxis<Axis.Position.Vertical.End> {
    val title = stringResource(R.string.workout_metric_strain)
    return VerticalAxis.rememberEnd(
        label = ChartDefaults.labelTextComponent(),
        valueFormatter =
            remember { CartesianValueFormatter { _, value, _ -> MetricFormatter.formatStrain(value.toFloat()) } },
        titleComponent = ChartDefaults.axisLabelTextComponent(),
        title = { title },
        itemPlacer = rememberCountItemPlacer(5),
        guideline = null,
    )
}

@Composable
private fun AcwrChart(
    chartData: AcwrChartData,
    scrollState: VicoScrollState,
    zoomState: VicoZoomState,
    parentScrollInProgress: () -> Boolean,
) {
    var selectedState by remember(chartData.trimpPoints, chartData.ratioPoints, chartData.rangeStartMs) {
        mutableStateOf<AcwrSelectedState?>(null)
    }
    AutoDismissChartSelection(scrollState, parentScrollInProgress) { selectedState = null }
    var layerBounds by remember { mutableStateOf<Rect?>(null) }

    val plot = rememberAcwrPlot(chartData)
    val markerController = rememberLongPressMarkerController()
    val trimpColor = MaterialTheme.colorScheme.primary
    val ratioColor = MaterialTheme.colorScheme.tertiary

    Box(modifier = (if (plot.hasData) Modifier.testTag("AcwrChart") else Modifier).fillMaxWidth()) {
        CartesianChartHost(
            chart =
                rememberCartesianChart(
                    rememberRoundedColumnCartesianLayer(
                        columnColor = trimpColor,
                        rangeProvider = plot.rangeProviders.trimpRangeProvider,
                    ),
                    rememberCubicLineCartesianLayer(
                        lineColor = ratioColor,
                        rangeProvider = plot.rangeProviders.ratioRangeProvider,
                    ),
                    startAxis = rememberTrimpAxis(),
                    endAxis = rememberRatioAxis(),
                    bottomAxis = plot.bottomAxis,
                    marker = rememberBoundsTrackingMarker { layerBounds = it },
                    markerVisibilityListener =
                        rememberAcwrMarkerVisibilityListener(
                            trimpPoints = plot.trimpPoints,
                            ratioPoints = plot.ratioPoints,
                            onStateChanged = { selectedState = it },
                        ),
                    markerController = markerController,
                ),
            modelProducer = rememberAcwrModelProducer(plot.trimpPoints, plot.ratioPoints),
            scrollState = scrollState,
            zoomState = zoomState,
            modifier = Modifier.fillMaxWidth().height(CHART_HEIGHT).then(markerController.scrubGate),
        )
        AcwrChartOverlay(
            selectedState = selectedState?.withComputedLineCanvasY(plot.rangeProviders.ratioAxisMax, layerBounds),
            trimpColor = trimpColor,
            ratioColor = ratioColor,
            layerBounds = layerBounds,
            chartHeight = CHART_HEIGHT,
            modifier = Modifier.fillMaxWidth(),
        )
        rememberAcwrTooltipData(selectedState, chartData.rangeStartMs, chartData.granularity, plot.periodLabels)?.let {
            DataPointTooltip(isVisible = true, data = it, onDismissRequest = { selectedState = null })
        }
    }
}
