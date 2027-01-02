package app.readylytics.health.core.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration

internal const val REFERENCE_LINE_ALPHA = 0.6f
private val LINE_WIDTH = 2.dp
private val DOT_LENGTH = 0.5.dp
private val DOT_GAP = 5.5.dp

/** Dotted horizontal lines at [values]; a value outside the chart's range is left out. */
@Composable
fun rememberReferenceLines(values: List<Float>): Decoration {
    val color = referenceLineColor()
    return remember(values, color) { FlatReferenceLines(values.map(Float::toDouble), color) }
}

/** Dotted line through a reference that changes over time, such as the personal baseline. */
@Composable
internal fun rememberMovingReferenceLine(values: List<SlotValue>): Decoration {
    val color = referenceLineColor()
    return remember(values, color) { MovingReferenceLine(values, color) }
}

@Composable
internal fun referenceLineColor(): Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = REFERENCE_LINE_ALPHA)

/** Round dots, shared by the lines in a chart and their legend. */
internal fun dottedStroke(toPx: (Dp) -> Float): Stroke =
    Stroke(
        width = toPx(LINE_WIDTH),
        cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(toPx(DOT_LENGTH), toPx(DOT_GAP))),
    )

private class FlatReferenceLines(
    private val values: List<Double>,
    private val color: Color,
) : Decoration {
    override fun drawUnderLayers(context: CartesianDrawingContext) {
        val geometry = context.plotGeometry() ?: return
        val visible = values.filter(geometry::showsY)
        val path =
            Path().apply {
                visible.forEach { value ->
                    moveTo(geometry.bounds.left, geometry.y(value))
                    lineTo(geometry.bounds.right, geometry.y(value))
                }
            }
        context.drawDotted(path, color)
    }
}

private class MovingReferenceLine(
    private val values: List<SlotValue>,
    private val color: Color,
) : Decoration {
    override fun drawUnderLayers(context: CartesianDrawingContext) {
        val geometry = context.plotGeometry() ?: return
        val line = values.map { Offset(geometry.x(it.slot.toDouble()), geometry.y(it.value.toDouble())) }
        val start = line.firstOrNull() ?: return
        val path =
            Path().apply {
                moveTo(start.x, start.y)
                smoothThrough(line)
            }
        context.drawDotted(path, color)
    }
}

private fun CartesianDrawingContext.drawDotted(
    path: Path,
    color: Color,
) {
    val stroke = dottedStroke { it.pixels }
    with(mutableDrawScope) {
        clipRect(layerBounds.left, layerBounds.top, layerBounds.right, layerBounds.bottom) {
            drawPath(path, color, style = stroke)
        }
    }
}
