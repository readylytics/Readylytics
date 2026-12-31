package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.valueWithUnit
import app.readylytics.health.core.ui.components.CardTitle
import app.readylytics.health.core.ui.components.ChartDefaults
import app.readylytics.health.core.ui.components.DataPointTooltip
import app.readylytics.health.core.ui.components.DataPointTooltipData
import app.readylytics.health.core.ui.components.InvisibleMarker
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.VicoChartTooltipOverlay
import app.readylytics.health.core.ui.components.dismissOnMultiTouch
import app.readylytics.health.core.ui.components.rememberChartMarkerVisibilityListener
import app.readylytics.health.core.ui.components.rememberLongPressMarkerController
import app.readylytics.health.feature.workouts.R
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR

private const val TARGET_X_AXIS_LABELS = 6
private const val RANGE_PADDING_BPM = 5.0
private val CHART_HEIGHT = 200.dp

@Composable
fun TrimpBreakdownChart(
    chartData: List<Pair<Double, Double>>,
    durationMinutes: Int,
    parentScrollInProgress: () -> Boolean = { false },
) {
    NeutralCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(MaterialTheme.spacing.medium)) {
            CardTitle(text = stringResource(CoreUiR.string.heart_rate_title))
            Spacer(Modifier.height(MaterialTheme.spacing.medium))
            if (chartData.isEmpty()) {
                Text(stringResource(R.string.message_no_hr_data))
            } else {
                HrChart(chartData, durationMinutes, parentScrollInProgress)
            }
        }
    }
}

/** The tapped point of [chartData], with the canvas position its tooltip points at. */
private class HrChartSelection(
    private val chartData: List<Pair<Double, Double>>,
) {
    var index by mutableStateOf<Int?>(null)
        private set
    var pointOffset by mutableStateOf<Offset?>(null)
        private set

    val point: Pair<Double, Double>? get() = index?.let(chartData::getOrNull)

    fun selectAtMinute(
        minute: Int,
        canvasOffset: Offset,
    ) {
        pointOffset = canvasOffset
        index =
            chartData.indexOfFirst { it.first.roundToInt() == minute }.takeIf { it != -1 }
                ?: chartData.indexOfFirst { it.first >= minute }.coerceAtLeast(0)
    }

    fun selectPrevious() {
        index = index?.minus(1)?.takeIf { it >= 0 } ?: chartData.lastIndex
    }

    fun selectNext() {
        index = index?.plus(1)?.takeIf { it <= chartData.lastIndex } ?: 0
    }

    fun clear() {
        index = null
        pointOffset = null
    }
}

@Composable
private fun HrChart(
    chartData: List<Pair<Double, Double>>,
    durationMinutes: Int,
    parentScrollInProgress: () -> Boolean,
) {
    val selection = remember(chartData) { HrChartSelection(chartData) }

    // Clear the tooltip when the parent list scrolls vertically.
    val currentParentScrollInProgress by rememberUpdatedState(parentScrollInProgress)
    // Gesture handlers outlive a data change, so they must look up the current selection.
    val currentSelection by rememberUpdatedState(selection)
    LaunchedEffect(Unit) {
        snapshotFlow { currentParentScrollInProgress() }.collect { if (it) currentSelection.clear() }
    }

    val markerController = rememberLongPressMarkerController()
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("TrimpBreakdownChartCanvas")
                .hrChartSemantics(selection)
                .dismissOnMultiTouch { currentSelection.clear() },
    ) {
        CartesianChartHost(
            chart =
                rememberCartesianChart(
                    rememberHrLineLayer(chartData),
                    startAxis = rememberBpmAxis(),
                    bottomAxis = rememberMinutesAxis(durationMinutes),
                    marker = InvisibleMarker,
                    markerVisibilityListener =
                        rememberChartMarkerVisibilityListener(
                            onPointSelected = { x, _, canvasX, canvasY ->
                                val minute = x.toInt().coerceIn(0, durationMinutes - 1)
                                currentSelection.selectAtMinute(minute, Offset(canvasX, canvasY))
                            },
                        ),
                    markerController = markerController,
                ),
            modelProducer = rememberHrModelProducer(chartData),
            zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
            modifier = Modifier.fillMaxWidth().height(CHART_HEIGHT).then(markerController.scrubGate),
        )

        VicoChartTooltipOverlay(
            selectedPointOffset = selection.pointOffset,
            modifier = Modifier.fillMaxWidth().height(CHART_HEIGHT),
        )

        selection.point?.let { (minute, bpm) ->
            val offset = selection.pointOffset ?: Offset.Zero
            DataPointTooltip(
                isVisible = true,
                data =
                    DataPointTooltipData(
                        valueText = valueWithUnit(bpm.toInt().toString(), CoreUiR.string.unit_bpm),
                        dateText = valueWithUnit(minute.toInt().toString(), CoreUiR.string.unit_minutes),
                        offset = IntOffset(offset.x.toInt(), offset.y.toInt()),
                    ),
                onDismissRequest = selection::clear,
            )
        }
    }
}

@Composable
private fun Modifier.hrChartSemantics(selection: HrChartSelection): Modifier {
    val previousLabel = stringResource(CoreUiR.string.action_previous_point)
    val nextLabel = stringResource(CoreUiR.string.action_next_point)
    val clearLabel = stringResource(CoreUiR.string.action_clear_selection)
    val summary = stringResource(R.string.chart_accessibility_trimp_summary)
    val selectedDescription =
        selection.point?.let { (minute, bpm) ->
            stringResource(
                R.string.chart_accessibility_selected_trimp,
                valueWithUnit(bpm.toInt().toString(), CoreUiR.string.unit_bpm),
                valueWithUnit(minute.toInt().toString(), CoreUiR.string.unit_minutes),
            )
        } ?: stringResource(CoreUiR.string.chart_accessibility_no_selection)
    val actions =
        buildList {
            add(selectionAction(previousLabel, selection::selectPrevious))
            add(selectionAction(nextLabel, selection::selectNext))
            if (selection.index != null) add(selectionAction(clearLabel, selection::clear))
        }
    return semantics {
        contentDescription = summary
        stateDescription = selectedDescription
        customActions = actions
    }
}

private fun selectionAction(
    label: String,
    onAction: () -> Unit,
) = CustomAccessibilityAction(label) {
    onAction()
    true
}

@Composable
private fun rememberHrModelProducer(chartData: List<Pair<Double, Double>>): CartesianChartModelProducer {
    val modelProducer = remember { CartesianChartModelProducer() }
    LaunchedEffect(chartData) {
        modelProducer.runTransaction {
            lineModel { series(x = chartData.map { it.first }, y = chartData.map { it.second }) }
        }
    }
    return modelProducer
}

@Composable
private fun rememberHrLineLayer(chartData: List<Pair<Double, Double>>): LineCartesianLayer {
    val rangeProvider =
        remember(chartData) {
            val values = chartData.map { it.second }
            CartesianLayerRangeProvider.fixed(
                minY = ((values.minOrNull() ?: 0.0) - RANGE_PADDING_BPM).coerceAtLeast(0.0),
                maxY = (values.maxOrNull() ?: 0.0) + RANGE_PADDING_BPM,
            )
        }
    val lineColor = MaterialTheme.colorScheme.primary
    val areaBrush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.3f), lineColor.copy(alpha = 0.0f)))
    return rememberLineCartesianLayer(
        lineProvider =
            LineCartesianLayer.LineProvider.series(
                LineCartesianLayer.rememberLine(
                    fill = LineCartesianLayer.LineFill.single(Fill(lineColor)),
                    areaFill = LineCartesianLayer.AreaFill.single(Fill(brush = areaBrush)),
                    interpolator = LineCartesianLayer.Interpolator.cubic(0.2f),
                ),
            ),
        rangeProvider = rangeProvider,
    )
}

private val WholeNumberFormatter = CartesianValueFormatter { _, value, _ -> value.roundToInt().toString() }

@Composable
private fun rememberBpmAxis(): VerticalAxis<Axis.Position.Vertical.Start> {
    val bpmLabel = stringResource(CoreUiR.string.unit_bpm)
    return VerticalAxis.rememberStart(
        label = ChartDefaults.labelTextComponent(),
        title = { bpmLabel },
        titleComponent = ChartDefaults.axisLabelTextComponent(),
        guideline = ChartDefaults.guidelineComponent(),
        valueFormatter = WholeNumberFormatter,
    )
}

@Composable
private fun rememberMinutesAxis(durationMinutes: Int): HorizontalAxis<Axis.Position.Horizontal.Bottom> {
    val minutesLabel = stringResource(R.string.label_minutes)
    return HorizontalAxis.rememberBottom(
        label = ChartDefaults.labelTextComponent(),
        title = { minutesLabel },
        titleComponent = ChartDefaults.axisLabelTextComponent(),
        guideline = ChartDefaults.guidelineComponent(),
        valueFormatter = WholeNumberFormatter,
        itemPlacer = remember(durationMinutes) { minuteItemPlacer(durationMinutes) },
    )
}

private fun minuteItemPlacer(durationMinutes: Int): HorizontalAxis.ItemPlacer {
    val labelMinutes = computeLabelMinutes(durationMinutes, TARGET_X_AXIS_LABELS)
    val base = HorizontalAxis.ItemPlacer.aligned(spacing = { 1 }, addExtremeLabelPadding = true)
    return object : HorizontalAxis.ItemPlacer by base {
        override fun getLabelValues(
            context: CartesianDrawingContext,
            visibleXRange: ClosedFloatingPointRange<Double>,
            fullXRange: ClosedFloatingPointRange<Double>,
            maxLabelWidth: Float,
        ): List<Double> = labelMinutes.filter { it in fullXRange }
    }
}

private fun computeLabelMinutes(
    durationMinutes: Int,
    target: Int,
): List<Double> {
    val intervals = (target - 1).coerceAtLeast(1)
    return when {
        durationMinutes <= 0 -> listOf(0.0)
        durationMinutes <= intervals -> (0..durationMinutes).map { it.toDouble() }
        else -> {
            val step = durationMinutes.toDouble() / intervals
            (0..intervals).map { (it * step).roundToInt().toDouble() }.distinct()
        }
    }
}
