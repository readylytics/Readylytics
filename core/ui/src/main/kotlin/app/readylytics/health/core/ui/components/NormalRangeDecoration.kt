package app.readylytics.health.core.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val BAND_ALPHA = 0.15f
private val CORNER_RADIUS = 14.dp

/** One soft rounded band behind the values: the metric's normal range. */
@Composable
fun rememberNormalRangeDecoration(
    zones: TrendZones,
    slots: TrendSlots,
): Decoration {
    val color = normalRangeColor()
    return remember(zones, slots, color) { NormalRangeDecoration(zones.normalRangeSegments(slots), color) }
}

@Composable
internal fun normalRangeColor(): Color = MaterialTheme.colorScheme.primary.copy(alpha = BAND_ALPHA)

private class NormalRangeDecoration(
    private val segments: List<RangeSegment>,
    private val color: Color,
) : Decoration {
    override fun drawUnderLayers(context: CartesianDrawingContext) {
        val geometry = context.plotGeometry() ?: return
        val cornerRadius = with(context) { CORNER_RADIUS.pixels }
        with(context.mutableDrawScope) {
            val bounds = geometry.bounds
            clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
                segments.forEach { drawPath(bandPath(it, geometry, cornerRadius), color) }
            }
        }
    }
}

private fun bandPath(
    segment: RangeSegment,
    geometry: PlotGeometry,
    cornerRadius: Float,
): Path {
    val top = segment.points.map { Offset(geometry.x(it.slot.toDouble()), geometry.y(it.band.upperBound)) }
    val bottom = segment.points.map { Offset(geometry.x(it.slot.toDouble()), geometry.y(it.band.lowerBound)) }
    // An end that runs off the chart reaches the plot edge, or the outermost value when that is scrolled away.
    val left = if (segment.start.isInfinite()) min(geometry.bounds.left, top.first().x) else geometry.x(segment.start)
    val right = if (segment.end.isInfinite()) max(geometry.bounds.right, top.last().x) else geometry.x(segment.end)
    val leftRadius = fittingRadius(cornerRadius, bottom.first().y - top.first().y, top.first().x - left)
    val rightRadius = fittingRadius(cornerRadius, bottom.last().y - top.last().y, right - top.last().x)

    return Path().apply {
        moveTo(left, top.first().y + leftRadius)
        quadraticTo(left, top.first().y, left + leftRadius, top.first().y)
        lineTo(top.first().x, top.first().y)
        smoothThrough(top)
        lineTo(right - rightRadius, top.last().y)
        quadraticTo(right, top.last().y, right, top.last().y + rightRadius)
        lineTo(right, bottom.last().y - rightRadius)
        quadraticTo(right, bottom.last().y, right - rightRadius, bottom.last().y)
        lineTo(bottom.last().x, bottom.last().y)
        smoothThrough(bottom.asReversed())
        lineTo(left + leftRadius, bottom.first().y)
        quadraticTo(left, bottom.first().y, left, bottom.first().y - leftRadius)
        close()
    }
}

/** The largest corner that fits the band's height and the straight piece next to it. */
private fun fittingRadius(
    wanted: Float,
    height: Float,
    straightLength: Float,
): Float = minOf(wanted, abs(height) / 2f, abs(straightLength))
