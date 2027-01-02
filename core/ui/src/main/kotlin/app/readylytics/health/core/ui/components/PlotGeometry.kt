package app.readylytics.health.core.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext

/**
 * Maps chart values to pixels the way Vico lays out its layers: the first value sits behind the start
 * padding, the distance between values follows the zoom, and scrolling shifts all of them.
 */
internal class PlotGeometry(
    val bounds: Rect,
    private val xAxis: XAxis,
    private val minY: Double,
    private val maxY: Double,
) {
    /** [firstValueX] is the pixel position of [minX]; each [step] further moves by [spacing] pixels. */
    class XAxis(
        val minX: Double,
        val step: Double,
        val firstValueX: Float,
        val spacing: Float,
    )

    fun x(value: Double): Float = xAxis.firstValueX + ((value - xAxis.minX) / xAxis.step).toFloat() * xAxis.spacing

    /** Values beyond the visible range land on its edge. */
    fun y(value: Double): Float {
        val fraction = (value.coerceIn(minY, maxY) - minY) / (maxY - minY)
        return bounds.bottom - bounds.height * fraction.toFloat()
    }

    fun showsY(value: Double): Boolean = value in minY..maxY
}

/** Null while the chart has no vertical extent to draw in. */
internal fun CartesianDrawingContext.plotGeometry(): PlotGeometry? {
    val yRange = ranges.getYRange(null)
    if (yRange.length <= 0.0) return null
    val startEdge = if (isLtr) layerBounds.left else layerBounds.right
    return PlotGeometry(
        bounds = layerBounds,
        xAxis =
            PlotGeometry.XAxis(
                minX = ranges.minX,
                step = ranges.xStep,
                firstValueX = startEdge + layoutDirectionMultiplier * layerDimensions.startPadding - scroll,
                spacing = layoutDirectionMultiplier * layerDimensions.xSpacing,
            ),
        minY = yRange.minY,
        maxY = yRange.maxY,
    )
}

/** Continues from the first of [points], where the path has to be already, through the others. */
internal fun Path.smoothThrough(points: List<Offset>) {
    points.zipWithNext { from, to ->
        val middle = (from.x + to.x) / 2f
        cubicTo(middle, from.y, middle, to.y, to.x, to.y)
    }
}
