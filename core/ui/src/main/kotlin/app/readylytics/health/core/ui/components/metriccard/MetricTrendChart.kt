package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

const val UNIVERSAL_TREND_TAG = "dashboard_metric_trend"

private val TREND_LINE_WIDTH = 2.5.dp
private val TREND_DOT_RADIUS = 4.5.dp
private val REFERENCE_WIDTH = 1.5.dp
private val REFERENCE_DASH_LENGTH = 4.dp
private const val REFERENCE_ALPHA = 0.5f

/**
 * Sparkline of [history] with its dashed reference and a dot on the selected day, or a short note
 * when there are fewer than two days with data.
 */
@Composable
fun MetricTrendChart(
    history: UniversalMetricHistory?,
    lineColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    if (history == null || !history.canDrawLine) {
        HistoryEmptyState(contentColor, modifier)
        return
    }
    val referenceColor = contentColor.copy(alpha = REFERENCE_ALPHA)
    Canvas(modifier = modifier.testTag(UNIVERSAL_TREND_TAG)) {
        // Large font scales can leave no room for the chart; drawing then would spill over the text.
        if (size.height <= 2 * TREND_DOT_RADIUS.toPx()) return@Canvas
        val geometry = trendGeometry(history, size, TREND_DOT_RADIUS.toPx())
        drawReferenceLine(geometry.reference, referenceColor)
        geometry.runs.forEach { drawRun(it, lineColor) }
        geometry.selectedDay?.let { drawCircle(lineColor, TREND_DOT_RADIUS.toPx(), it) }
    }
}

internal fun DrawScope.drawReferenceLine(
    points: List<Offset>,
    color: Color,
) {
    if (points.isEmpty()) return
    val dash = REFERENCE_DASH_LENGTH.toPx()
    drawPath(
        path = smoothPath(points),
        color = color,
        style =
            Stroke(
                width = REFERENCE_WIDTH.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
            ),
    )
}

private fun DrawScope.drawRun(
    points: List<Offset>,
    color: Color,
) {
    if (points.size == 1) {
        drawCircle(color, TREND_LINE_WIDTH.toPx(), points.first())
        return
    }
    drawPath(smoothPath(points), color, style = Stroke(width = TREND_LINE_WIDTH.toPx(), cap = StrokeCap.Round))
}

// Cubic segments with horizontal control points: smooth, and never overshooting a day's value.
private fun smoothPath(points: List<Offset>): Path =
    Path().apply {
        moveTo(points.first().x, points.first().y)
        points.zipWithNext { from, to ->
            val middle = (from.x + to.x) / 2f
            cubicTo(middle, from.y, middle, to.y, to.x, to.y)
        }
    }
