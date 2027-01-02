package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.ui.components.ChartAxisScale
import app.readylytics.health.core.ui.components.FixedLabelPlacer
import app.readylytics.health.core.ui.components.InvisibleMarker
import app.readylytics.health.core.ui.components.exactScale
import app.readylytics.health.core.ui.components.rangeProvider
import app.readylytics.health.core.ui.components.rememberBottomAxis
import app.readylytics.health.core.ui.components.rememberChartLine
import app.readylytics.health.core.ui.components.rememberChartMarkerVisibilityListener
import app.readylytics.health.core.ui.components.rememberLongPressMarkerController
import app.readylytics.health.core.ui.components.rememberTrendValueAxis
import com.patrykandpatrick.vico.compose.cartesian.CartesianChart
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState

internal val DistanceChartHeight = 200.dp

private const val MIN_X_SPAN = 0.1
private const val X_STEP = 0.1

/** Minutes per kilometre or mile, in steps that read well as m:ss: 0:15, 0:30, then whole minutes. */
private val PaceTickSteps = sequenceOf(0.25, 0.5) + generateSequence(1.0) { it * 2 }

@Composable
internal fun DistanceSeriesCartesianChart(
    points: List<Pair<Double, Double>>,
    kind: DistanceSeriesKind,
    units: DistanceSeriesUnits,
    lineColor: Color,
    selection: DistanceChartSelection,
) {
    val markerController = rememberLongPressMarkerController()
    CartesianChartHost(
        chart = rememberDistanceCartesianChart(points, kind, units, lineColor, selection, markerController),
        modelProducer = rememberDistanceSeriesModel(points),
        zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
        modifier = Modifier.fillMaxWidth().height(DistanceChartHeight).then(markerController.scrubGate),
    )
}

@Composable
private fun rememberDistanceSeriesModel(points: List<Pair<Double, Double>>): CartesianChartModelProducer {
    val modelProducer = remember { CartesianChartModelProducer() }
    LaunchedEffect(points) {
        if (points.isEmpty()) return@LaunchedEffect
        modelProducer.runTransaction {
            lineModel {
                series(
                    x = points.map { it.first },
                    y = points.map { it.second },
                )
            }
        }
    }
    return modelProducer
}

@Composable
private fun rememberDistanceCartesianChart(
    points: List<Pair<Double, Double>>,
    kind: DistanceSeriesKind,
    units: DistanceSeriesUnits,
    lineColor: Color,
    selection: DistanceChartSelection,
    markerController: CartesianMarkerController,
): CartesianChart {
    val maxDistance = points.lastOrNull()?.first ?: 0.0
    val scale = remember(points, kind) { distanceSeriesScale(points, kind) }
    val markerVisibilityListener =
        rememberChartMarkerVisibilityListener(
            onPointSelected = { x, _, canvasX, canvasY ->
                selection.pointOffset = Offset(canvasX, canvasY)
                selection.index = nearestPointIndex(points, x)
            },
        )
    return rememberCartesianChart(
        rememberLineCartesianLayer(
            lineProvider = LineCartesianLayer.LineProvider.series(rememberChartLine(lineColor, kind.areaAlpha)),
            rangeProvider =
                remember(scale, maxDistance) {
                    scale.rangeProvider(minX = 0.0, maxX = maxDistance.coerceAtLeast(MIN_X_SPAN))
                },
        ),
        startAxis =
            rememberTrendValueAxis(
                ticks = scale.ticks,
                valueFormatter = CartesianValueFormatter { _, value, _ -> formatSeriesValue(kind, value) },
            ),
        bottomAxis = rememberDistanceBottomAxis(units, maxDistance),
        marker = InvisibleMarker,
        markerVisibilityListener = markerVisibilityListener,
        markerController = markerController,
        getXStep = { _, _, _ -> X_STEP },
    )
}

internal fun distanceSeriesScale(
    points: List<Pair<Double, Double>>,
    kind: DistanceSeriesKind,
): ChartAxisScale {
    val range = seriesYRange(points.map { it.second }, kind.yMargin)
    return when (kind) {
        DistanceSeriesKind.PACE -> exactScale(range.start, range.endInclusive, PaceTickSteps)
        DistanceSeriesKind.SPEED,
        DistanceSeriesKind.ELEVATION,
        -> exactScale(range.start, range.endInclusive)
    }
}

@Composable
private fun rememberDistanceBottomAxis(
    units: DistanceSeriesUnits,
    maxDistance: Double,
) = rememberBottomAxis(
    itemPlacer = remember(maxDistance) { FixedLabelPlacer(distanceTicks(maxDistance)) },
    valueFormatter = CartesianValueFormatter { _, value, _ -> formatDistanceTick(value, maxDistance) },
    title = units.distance,
)
