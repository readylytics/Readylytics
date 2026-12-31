package app.readylytics.health.feature.vitals.bloodpressure

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.LocalExtendedColors
import app.readylytics.health.core.model.domain.service.HealthMetricsService
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.components.ChartDefaults
import app.readylytics.health.core.ui.components.EmptyChartPlaceholder
import app.readylytics.health.core.ui.components.InvisibleMarker
import app.readylytics.health.core.ui.components.VicoChartTooltipOverlay
import app.readylytics.health.core.ui.components.ZoneBandDecoration
import app.readylytics.health.core.ui.components.rememberChartLine
import app.readylytics.health.core.ui.components.rememberChartMarkerVisibilityListener
import app.readylytics.health.core.ui.components.rememberChartPoints
import app.readylytics.health.core.ui.components.rememberLongPressMarkerController
import app.readylytics.health.core.ui.components.rememberZoneBandColors
import com.patrykandpatrick.vico.compose.cartesian.CartesianChart
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.VicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.VicoZoomState
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration
import com.patrykandpatrick.vico.compose.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR

private const val AXIS_PADDING = 10f
private const val LOWEST_AXIS_VALUE = 30f
private const val HIGHEST_AXIS_VALUE = 220f
private const val OPTIMAL_BAND_ALPHA = 0.45f

// Figure space: as wide as a digit, so both charts' labels take the same width.
private const val DIGIT_PADDING = '\u2007'
private const val AXIS_LABEL_DIGITS = 3

/**
 * Trend of one blood pressure [series]. The selection is shared with the other series' chart, so it
 * is passed in, and [onSelect] reports a new one.
 */
@Composable
internal fun SingleBloodPressureChart(
    series: BloodPressureSeries,
    points: List<DailyDataPoint>,
    period: BloodPressurePeriod,
    selection: BloodPressureSelection?,
    onSelect: (BloodPressureSelection) -> Unit,
    scrollState: VicoScrollState,
    zoomState: VicoZoomState,
    modifier: Modifier = Modifier,
) {
    val validPoints = remember(points) { points.filter { it.value != null } }
    if (validPoints.isEmpty()) {
        EmptyChartPlaceholder(modifier = modifier)
        return
    }
    val axisRange = remember(validPoints) { bloodPressureAxisRange(validPoints.mapNotNull { it.value }) }
    val markerController = rememberLongPressMarkerController()

    Box(modifier = modifier.fillMaxWidth()) {
        CartesianChartHost(
            chart = rememberBloodPressureChart(series, period, axisRange, onSelect, markerController),
            modelProducer = rememberBloodPressureModel(validPoints),
            scrollState = scrollState,
            zoomState = zoomState,
            modifier = Modifier.fillMaxWidth().height(BLOOD_PRESSURE_CHART_HEIGHT).then(markerController.scrubGate),
        )
        VicoChartTooltipOverlay(
            selectedPointOffset = null,
            chartHeight = BLOOD_PRESSURE_CHART_HEIGHT,
            pointColor = series.color(),
            externalCanvasX = selection?.canvasX,
            externalDataY = validPoints.firstOrNull { it.dayOffset == selection?.dayOffset }?.value?.toDouble(),
            minY = axisRange.start,
            maxY = axisRange.endInclusive,
        )
    }
}

/** Fits the axis around [values], within what a blood pressure can plausibly be. */
internal fun bloodPressureAxisRange(values: List<Float>): ClosedFloatingPointRange<Double> {
    val low = (values.min() - AXIS_PADDING).coerceAtLeast(LOWEST_AXIS_VALUE)
    val high = (values.max() + AXIS_PADDING).coerceAtMost(HIGHEST_AXIS_VALUE)
    return low.toDouble()..high.toDouble()
}

@Composable
private fun rememberBloodPressureModel(validPoints: List<DailyDataPoint>): CartesianChartModelProducer {
    val modelProducer = remember { CartesianChartModelProducer() }
    LaunchedEffect(validPoints) {
        modelProducer.runTransaction {
            lineModel {
                series(
                    x = validPoints.map { it.dayOffset },
                    y = validPoints.mapNotNull { it.value?.toDouble() },
                )
            }
        }
    }
    return modelProducer
}

@Composable
private fun rememberBloodPressureChart(
    series: BloodPressureSeries,
    period: BloodPressurePeriod,
    axisRange: ClosedFloatingPointRange<Double>,
    onSelect: (BloodPressureSelection) -> Unit,
    markerController: CartesianMarkerController,
): CartesianChart {
    val rangeProvider =
        remember(axisRange, period.days) {
            CartesianLayerRangeProvider.fixed(
                minX = 0.0,
                maxX = (period.days - 1).toDouble(),
                minY = axisRange.start,
                maxY = axisRange.endInclusive,
            )
        }
    val line = rememberChartLine(series.color(), pointProvider = rememberChartPoints(series.color()))
    return rememberCartesianChart(
        rememberLineCartesianLayer(
            lineProvider = remember(line) { LineCartesianLayer.LineProvider.series(line) },
            rangeProvider = rangeProvider,
        ),
        startAxis = rememberBloodPressureAxis(),
        bottomAxis = rememberPeriodAxis(period),
        decorations = rememberBloodPressureDecorations(series, axisRange),
        marker = InvisibleMarker,
        markerVisibilityListener =
            rememberChartMarkerVisibilityListener { x, _, canvasX, canvasY ->
                onSelect(BloodPressureSelection(x.toInt(), canvasX, canvasY))
            },
        markerController = markerController,
    )
}

@Composable
private fun rememberBloodPressureAxis(): VerticalAxis<Axis.Position.Vertical.Start> {
    val unit = stringResource(CoreUiR.string.unit_mmHg)
    val formatter =
        remember {
            CartesianValueFormatter { _, value, _ ->
                value.roundToInt().toString().padStart(AXIS_LABEL_DIGITS, DIGIT_PADDING)
            }
        }
    return VerticalAxis.rememberStart(
        label = ChartDefaults.labelTextComponent(),
        valueFormatter = formatter,
        guideline = ChartDefaults.guidelineComponent(),
        title = { unit },
        titleComponent = ChartDefaults.axisLabelTextComponent(),
    )
}

@Composable
private fun rememberPeriodAxis(period: BloodPressurePeriod): HorizontalAxis<Axis.Position.Horizontal.Bottom> =
    HorizontalAxis.rememberBottom(
        label = ChartDefaults.labelTextComponent(),
        valueFormatter = ChartDefaults.rememberPeriodFormatter(period.startMs, period.granularity),
        itemPlacer =
            ChartDefaults.rememberTrendAxisItemPlacer(
                rangeDays = period.days,
                granularity = period.granularity,
                rangeStartMs = period.startMs,
            ),
        guideline = ChartDefaults.guidelineComponent(),
    )

/** Status bands behind the line, and the series' reference value. */
@Composable
private fun rememberBloodPressureDecorations(
    series: BloodPressureSeries,
    axisRange: ClosedFloatingPointRange<Double>,
): List<Decoration> {
    val zoneBands =
        remember(series) {
            when (series) {
                BloodPressureSeries.SYSTOLIC -> HealthMetricsService().systolicReferenceBands()
                BloodPressureSeries.DIASTOLIC -> HealthMetricsService().diastolicReferenceBands()
            }
        }
    val bandColors =
        rememberZoneBandColors(
            zoneBands = zoneBands,
            extendedColors = LocalExtendedColors.current,
            primaryContainer = MaterialTheme.colorScheme.primaryContainer,
            errorContainer = MaterialTheme.colorScheme.errorContainer,
            optimalAlpha = OPTIMAL_BAND_ALPHA,
        )
    val referenceLine =
        rememberLineComponent(fill = Fill(MaterialTheme.colorScheme.onSurfaceVariant), thickness = 1.dp)
    return remember(series, zoneBands, bandColors, axisRange, referenceLine) {
        listOf(
            ZoneBandDecoration(zoneBands, bandColors, axisRange.start, axisRange.endInclusive),
            HorizontalLine(y = { series.reference }, line = referenceLine),
        )
    }
}
