package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart

/**
 * One plot of a trend chart. A long press selects the day under the finger and dragging moves the
 * selection; a tap or scrolling ends it. Panels given the same [selection] and [viewport] act as one.
 */
@Composable
fun TrendPanel(
    layer: TrendLayer,
    modelProducer: CartesianChartModelProducer,
    axes: TrendPanelAxes,
    selection: TrendSelection,
    viewport: ChartViewport,
    height: Dp,
    modifier: Modifier = Modifier,
    decorations: List<Decoration> = emptyList(),
) {
    val markerController = rememberLongPressMarkerController(onTap = selection::clear)
    val guide = rememberSelectionGuide(selection)
    CartesianChartHost(
        chart =
            rememberCartesianChart(
                layer.layer,
                startAxis = axes.value,
                bottomAxis = axes.date,
                marker = InvisibleMarker,
                markerVisibilityListener = selection.listener,
                layerPadding = layer.paddingProvider,
                decorations = remember(decorations, guide) { decorations + guide },
                markerController = markerController,
            ),
        modelProducer = modelProducer,
        scrollState = viewport.scrollState,
        zoomState = viewport.zoomState,
        // Effects springs do not overshoot, so a line or column never passes its real value.
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        initialAnimationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .then(markerController.scrubGate),
        chartAreaHeight = height,
    )
}

/** Shows every slot, with or without data, over the values of [scale]. */
@Composable
fun rememberTrendRange(
    slots: TrendSlots,
    scale: ChartAxisScale,
): CartesianLayerRangeProvider =
    remember(slots, scale) {
        scale.rangeProvider(minX = 0.0, maxX = slots.last.toDouble())
    }

/** The values of this scale over [minX]..[maxX], or over the extent of the data where those are left out. */
fun ChartAxisScale.rangeProvider(
    minX: Double? = null,
    maxX: Double? = null,
): CartesianLayerRangeProvider = CartesianLayerRangeProvider.fixed(minX = minX, maxX = maxX, minY = min, maxY = max)

/** Keeps one producer for the chart's lifetime and refills it whenever [data] changes. */
@Composable
fun <T> rememberTrendModelProducer(
    data: T,
    fill: CartesianChartModelProducer.Transaction.(T) -> Unit,
): CartesianChartModelProducer {
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(data) { producer.runTransaction { fill(data) } }
    return producer
}
