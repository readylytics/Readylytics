package app.readylytics.health.feature.workouts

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
 * Marks the selected day on the ACWR (Training Load) chart: a guideline, an outline around its TRIMP
 * bar and a dot on its Strain Ratio. Draws nothing while [selectedState] is null.
 *
 * @param layerBounds    The bounding box of the chart data area, which keeps the guideline off the axes.
 * @param barThicknessDp Width of the column bars as declared in the Vico layer.
 * @param chartHeight    Height of the chart host; the overlay must match this exactly.
 */
@Composable
fun AcwrChartOverlay(
    selectedState: AcwrSelectedState?,
    trimpColor: Color,
    ratioColor: Color,
    layerBounds: Rect?,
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
            AcwrChartOverlayContent(
                selectedState = selectedState,
                trimpColor = trimpColor,
                ratioColor = ratioColor,
                layerBounds = layerBounds,
                barThicknessDp = barThicknessDp,
            )
        }
    }
}

@Composable
private fun AcwrChartOverlayContent(
    selectedState: AcwrSelectedState,
    trimpColor: Color,
    ratioColor: Color,
    layerBounds: Rect?,
    barThicknessDp: Dp,
) {
    val ringColor = MaterialTheme.colorScheme.cardContainer
    Canvas(modifier = Modifier.fillMaxSize()) {
        val x = selectedState.canvasX
        layerBounds?.let { bounds ->
            drawSelectionGuide(ratioColor, x, bounds.top, bounds.bottom)
            selectedState.barCanvasYTop?.let { top ->
                val halfBar = barThicknessDp.toPx() / 2f
                drawSelectedBarOutline(trimpColor, Rect(x - halfBar, top, x + halfBar, bounds.bottom), halfBar)
            }
        }
        selectedState.lineCanvasY?.let { drawSelectedPoint(ratioColor, ringColor, Offset(x, it)) }
    }
}
