package app.readylytics.health.core.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private const val GUIDE_ALPHA = 0.4f
private val GUIDE_WIDTH = 1.5.dp
private val POINT_RADIUS = 6.dp
private val RING_WIDTH = 2.dp
private val OUTLINE_GAP = 3.dp

/** Vertical line through the selected value. */
fun DrawScope.drawSelectionGuide(
    color: Color,
    x: Float,
    top: Float = 0f,
    bottom: Float = size.height,
) {
    drawLine(
        color = color.copy(alpha = GUIDE_ALPHA),
        start = Offset(x, top),
        end = Offset(x, bottom),
        strokeWidth = GUIDE_WIDTH.toPx(),
    )
}

/** Dot on the selected value. [ringColor], the surface behind the chart, lifts it off the line. */
fun DrawScope.drawSelectedPoint(
    color: Color,
    ringColor: Color,
    center: Offset,
) {
    drawCircle(color = ringColor, radius = (POINT_RADIUS + RING_WIDTH).toPx(), center = center)
    drawCircle(color = color, radius = POINT_RADIUS.toPx(), center = center)
}

/** Outline around the selected bar, a small gap away from it. */
fun DrawScope.drawSelectedBarOutline(
    color: Color,
    bar: Rect,
    cornerRadius: Float,
) {
    val gap = OUTLINE_GAP.toPx()
    val outline = bar.inflate(gap)
    drawRoundRect(
        color = color,
        topLeft = outline.topLeft,
        size = outline.size,
        cornerRadius = CornerRadius(cornerRadius + gap),
        style = Stroke(width = RING_WIDTH.toPx()),
    )
}
