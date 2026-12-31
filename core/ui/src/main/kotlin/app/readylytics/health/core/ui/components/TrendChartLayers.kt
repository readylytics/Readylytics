package app.readylytics.health.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.readylytics.health.core.ui.common.DailyDataPoint
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer

@Composable
internal fun rememberTrendLineProvider(
    dotColor: Color,
    baselineColor: Color,
    historicalBaseline: List<DailyDataPoint>?,
): LineCartesianLayer.LineProvider {
    val line = rememberChartLine(dotColor, pointProvider = rememberChartPoints(dotColor))
    val historicalBaselineLine = rememberChartLine(baselineColor, areaAlpha = 0f)

    return remember(line, historicalBaselineLine, historicalBaseline) {
        if (!historicalBaseline.isNullOrEmpty()) {
            LineCartesianLayer.LineProvider.series(line, historicalBaselineLine)
        } else {
            LineCartesianLayer.LineProvider.series(line)
        }
    }
}
