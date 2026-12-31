package app.readylytics.health.feature.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.ui.components.drawSelectedBarOutline
import app.readylytics.health.core.ui.components.drawSelectedPoint
import app.readylytics.health.core.ui.components.drawSelectionGuide

/**
 * Marks the selected night on the Sleep Trend chart: a guideline, an outline around its sleep window
 * and a dot on its actual duration.
 */
@Composable
fun SleepTrendOverlay(
    selectedState: SleepTrendSelectedState?,
    barColor: Color,
    lineColor: Color,
    modifier: Modifier = Modifier,
    barThicknessDp: Dp = 8.dp,
    chartHeight: Dp = 220.dp,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(chartHeight),
    ) {
        if (selectedState != null) {
            SleepTrendOverlayContent(
                selectedState = selectedState,
                barColor = barColor,
                lineColor = lineColor,
                barThicknessDp = barThicknessDp,
            )
        }
    }
}

@Composable
private fun SleepTrendOverlayContent(
    selectedState: SleepTrendSelectedState,
    barColor: Color,
    lineColor: Color,
    barThicknessDp: Dp,
) {
    val ringColor = MaterialTheme.colorScheme.cardContainer
    Canvas(modifier = Modifier.fillMaxSize()) {
        val canvasX = selectedState.canvasX.coerceIn(0f, size.width)
        drawSelectionGuide(lineColor, canvasX)

        val barTop = selectedState.barCanvasYTop
        val barBottom = selectedState.barCanvasYBottom
        if (barTop != null && barBottom != null && barBottom > barTop) {
            val halfBar = barThicknessDp.toPx() / 2f
            drawSelectedBarOutline(barColor, Rect(canvasX - halfBar, barTop, canvasX + halfBar, barBottom), halfBar)
        }
        selectedState.lineCanvasY?.let { drawSelectedPoint(lineColor, ringColor, Offset(canvasX, it)) }
    }
}
