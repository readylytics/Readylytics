package app.readylytics.health.core.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.dimens

/**
 * Goal-style bars/gauges (RAS, Steps) fill only this fraction of their track/arc at the goal or
 * max value, leaving headroom in the remaining width/sweep to visually show overshoot past goal.
 */
const val GOAL_FILL_CAP_FRACTION: Float = 0.75f

/** Space between the filled part of a bar or gauge and the rest of its track. */
internal val METRIC_TRACK_GAP: Dp = 4.dp

// The value marker dot is strictly opt-in: legacy callers (StepsCard, RasWeeklyBar) render a bare
// track+fill+ticks and must not draw a marker by default.
internal fun shouldDrawValueMarker(
    showMarker: Boolean,
    progressFraction: Float?,
    progressToDraw: Float,
): Boolean = showMarker && progressFraction != null && progressToDraw > 0f

@Composable
fun M3MetricBar(
    progressFraction: Float?,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    tickColor: Color = activeColor,
    barHeight: Dp = MaterialTheme.dimens.metricTrackThickness,
    markerColor: Color = activeColor,
    markerDiameter: Dp = MaterialTheme.dimens.metricGaugeMarkerDiameter,
    showMarker: Boolean = false,
    animateProgress: Boolean = true,
) {
    val clamped = progressFraction?.coerceIn(0f, 1f) ?: 0f
    val progressToDraw =
        if (animateProgress) {
            val animated by animateFloatAsState(
                targetValue = clamped,
                animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
                label = "bar_progress",
            )
            animated
        } else {
            clamped
        }
    val tickDiameter = MaterialTheme.dimens.metricGaugeTickDiameter

    Canvas(
        modifier =
            modifier
                .height(barHeight)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(progressToDraw, 0f..1f)
                },
    ) {
        val strokeWidth = size.height
        val centerY = size.height / 2f
        drawMetricBarTrack(trackColor, strokeWidth, centerY, progressToDraw)
        if (progressToDraw > 0f) {
            drawMetricBarFill(activeColor, progressToDraw, strokeWidth, centerY)
        }
        drawMetricBarTicks(tickColor, tickDiameter.toPx() / 2f, progressToDraw, strokeWidth, centerY)
        if (shouldDrawValueMarker(showMarker, progressFraction, progressToDraw)) {
            drawMetricBarMarker(markerColor, markerDiameter.toPx() / 2f, progressToDraw, strokeWidth, centerY)
        }
    }
}

// The track starts a small gap after the fill's round end, and is left out once there is no room for it.
private fun DrawScope.drawMetricBarTrack(
    trackColor: Color,
    strokeWidth: Float,
    centerY: Float,
    progressToDraw: Float,
) {
    val start = trackStartCenterX(progressToDraw, size.width, strokeWidth, METRIC_TRACK_GAP.toPx())
    val end = size.width - strokeWidth / 2f
    if (start > end) return
    drawLine(
        color = trackColor,
        start = Offset(start, centerY),
        end = Offset(end, centerY),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawMetricBarFill(
    activeColor: Color,
    progressToDraw: Float,
    strokeWidth: Float,
    centerY: Float,
) {
    drawLine(
        color = activeColor,
        start = Offset(strokeWidth / 2f, centerY),
        end = Offset(fillEndCenterX(progressToDraw, size.width, strokeWidth), centerY),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawMetricBarTicks(
    tickColor: Color,
    tickRadiusPx: Float,
    progressToDraw: Float,
    strokeWidth: Float,
    centerY: Float,
) {
    visibleTickFractions(
        progressToDraw,
        // Ticks only sit on the visible track, never in the gap before it.
        capCoverageFraction(progressToDraw, size.width, 2 * (strokeWidth + METRIC_TRACK_GAP.toPx())),
    ).forEach { fraction ->
        drawCircle(
            color = tickColor,
            radius = tickRadiusPx,
            center = Offset(size.width * fraction, centerY),
        )
    }
}

private fun DrawScope.drawMetricBarMarker(
    markerColor: Color,
    markerRadiusPx: Float,
    progressToDraw: Float,
    strokeWidth: Float,
    centerY: Float,
) {
    drawCircle(
        color = markerColor,
        radius = markerRadiusPx,
        center = Offset(fillEndCenterX(progressToDraw, size.width, strokeWidth), centerY),
    )
}
