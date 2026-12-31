package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.components.gaugeColor

const val UNIVERSAL_TREND_TAG = "dashboard_metric_trend"

private val TREND_LINE_WIDTH = 2.5.dp
private val TREND_REFERENCE_WIDTH = 1.5.dp
private val TREND_DASH_LENGTH = 4.dp
private val TREND_DOT_RADIUS = 4.5.dp
private const val TREND_REFERENCE_ALPHA = 0.5f

/**
 * Trend mode: value row on top, the last days as a line below. A delta pill sits beside the value;
 * longer plain secondary text goes under the chart so it is not squeezed.
 */
@Composable
internal fun UniversalTrendRenderer(
    presentation: UniversalMetricPresentation,
    trend: UniversalMetricTrend?,
    secondaryUsesPill: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val secondaryText = presentation.secondaryText?.takeIf(String::isNotBlank)
    val lineColor =
        if (presentation.visual.progressFraction() == null) {
            contentColor
        } else {
            presentation.colorStatus.gaugeColor()
        }

    Column(modifier = modifier.fillMaxSize()) {
        TrendValueRow(
            presentation = presentation,
            pillText = secondaryText.takeIf { secondaryUsesPill },
            contentColor = contentColor,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.extraSmall))
        MetricTrendChart(
            trend = trend,
            lineColor = lineColor,
            contentColor = contentColor,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        if (secondaryText != null && !secondaryUsesPill) {
            Text(
                text = secondaryText,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TrendValueRow(
    presentation: UniversalMetricPresentation,
    pillText: String?,
    contentColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall),
    ) {
        Text(
            text = presentation.valueText,
            style = MaterialTheme.typography.headlineMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alignByBaseline(),
        )
        if (presentation.unitText.isNotBlank()) {
            Text(
                text = presentation.unitText,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.8f),
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Box(
            modifier = Modifier.weight(1f).align(Alignment.CenterVertically),
            contentAlignment = Alignment.CenterEnd,
        ) {
            pillText?.let { UniversalMetricDeltaPill(it) }
        }
    }
}

/**
 * Sparkline of [trend] with its dashed reference and a dot on the selected day, or a short note
 * when there are fewer than two days with data.
 */
@Composable
fun MetricTrendChart(
    trend: UniversalMetricTrend?,
    lineColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    if (trend == null || !trend.isDrawable) {
        Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
            Text(
                text = stringResource(R.string.trend_not_enough_data),
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    val referenceColor = contentColor.copy(alpha = TREND_REFERENCE_ALPHA)
    Canvas(modifier = modifier.testTag(UNIVERSAL_TREND_TAG)) {
        // Large font scales can leave no room for the chart; drawing then would spill over the text.
        if (size.height <= 2 * TREND_DOT_RADIUS.toPx()) return@Canvas
        val geometry = trendGeometry(trend, size, TREND_DOT_RADIUS.toPx())
        geometry.referenceY?.let { drawReference(it, referenceColor) }
        geometry.runs.forEach { drawRun(it, lineColor) }
        geometry.selectedDay?.let { drawCircle(lineColor, TREND_DOT_RADIUS.toPx(), it) }
    }
}

private fun DrawScope.drawReference(
    y: Float,
    color: Color,
) {
    val dash = TREND_DASH_LENGTH.toPx()
    drawLine(
        color = color,
        start = Offset(0f, y),
        end = Offset(size.width, y),
        strokeWidth = TREND_REFERENCE_WIDTH.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
    )
}

// Cubic segments with horizontal control points: smooth, and never overshooting a day's value.
private fun DrawScope.drawRun(
    points: List<Offset>,
    color: Color,
) {
    if (points.size == 1) {
        drawCircle(color, TREND_LINE_WIDTH.toPx(), points.first())
        return
    }
    val path = Path().apply { moveTo(points.first().x, points.first().y) }
    points.zipWithNext { from, to ->
        val middle = (from.x + to.x) / 2f
        path.cubicTo(middle, from.y, middle, to.y, to.x, to.y)
    }
    drawPath(path, color, style = Stroke(width = TREND_LINE_WIDTH.toPx(), cap = StrokeCap.Round))
}

/** Screen-reader suffix describing whether a trend line is shown. */
@Composable
internal fun trendAccessibilitySuffix(trend: UniversalMetricTrend?): String =
    if (trend != null && trend.isDrawable) {
        stringResource(R.string.semantics_trend_available, trend.values.size)
    } else {
        stringResource(R.string.semantics_trend_unavailable)
    }
