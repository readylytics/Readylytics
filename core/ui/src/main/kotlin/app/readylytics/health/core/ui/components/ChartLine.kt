package app.readylytics.health.core.ui.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import kotlin.math.abs

private const val AREA_ALPHA = 0.3f
private const val CURVATURE = 0.2f
private const val X_TOLERANCE = 0.5
private val POINT_SIZE = 6.dp
private val SolidStroke = LineCartesianLayer.LineStroke.Continuous(thickness = 2.5.dp, cap = StrokeCap.Round)

/**
 * The look every trend line shares: one width, round ends, a gentle curve and an area fading out
 * below it. Pass 0 as [areaAlpha] for a line without an area.
 */
@Composable
fun rememberChartLine(
    color: Color,
    areaAlpha: Float = AREA_ALPHA,
    pointProvider: LineCartesianLayer.PointProvider? = null,
    stroke: LineCartesianLayer.LineStroke = SolidStroke,
): LineCartesianLayer.Line {
    val areaFill =
        remember(color, areaAlpha) {
            if (areaAlpha > 0f) {
                val fade = listOf(color.copy(alpha = areaAlpha), color.copy(alpha = 0f))
                LineCartesianLayer.AreaFill.single(Fill(brush = Brush.verticalGradient(fade)))
            } else {
                null
            }
        }
    return LineCartesianLayer.rememberLine(
        fill = remember(color) { LineCartesianLayer.LineFill.single(Fill(color)) },
        stroke = stroke,
        areaFill = areaFill,
        pointProvider = pointProvider,
        interpolator = remember { LineCartesianLayer.Interpolator.cubic(CURVATURE) },
    )
}

/** Marks every value of a [rememberChartLine] with a dot. */
@Composable
fun rememberChartPoints(color: Color): LineCartesianLayer.PointProvider {
    val point = rememberChartPoint(color)
    return remember(point) { LineCartesianLayer.PointProvider.single(point) }
}

/** Marks only the value at [x], or none when [x] is null. */
@Composable
fun rememberSingleChartPoint(
    color: Color,
    x: Double?,
): LineCartesianLayer.PointProvider? {
    val point = rememberChartPoint(color)
    return remember(point, x) { x?.let { SingleEntryPointProvider(point, it) } }
}

@Composable
private fun rememberChartPoint(color: Color): LineCartesianLayer.Point {
    val dot = rememberShapeComponent(fill = Fill(color), shape = CircleShape)
    return remember(dot) { LineCartesianLayer.Point(dot, POINT_SIZE) }
}

private class SingleEntryPointProvider(
    private val point: LineCartesianLayer.Point,
    private val targetX: Double,
) : LineCartesianLayer.PointProvider {
    override fun getPoint(
        entry: LineCartesianLayerModel.Entry,
        extraStore: ExtraStore,
    ): LineCartesianLayer.Point? = point.takeIf { abs(entry.x - targetX) <= X_TOLERANCE }

    override fun getLargestPoint(extraStore: ExtraStore): LineCartesianLayer.Point = point
}
