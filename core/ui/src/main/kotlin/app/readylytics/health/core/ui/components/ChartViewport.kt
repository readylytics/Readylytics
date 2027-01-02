package app.readylytics.health.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.readylytics.health.core.ui.common.TimeRange
import com.patrykandpatrick.vico.compose.cartesian.VicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.VicoZoomState
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState

private val MAX_ZOOM = Zoom.fixed(6f)

/** Scroll and zoom of one chart, or of several that move together, and the page around it. */
@Stable
class ChartViewport(
    val scrollState: VicoScrollState,
    val zoomState: VicoZoomState,
    val parentScrollInProgress: () -> Boolean = { false },
)

/**
 * Viewport for one [range]; it starts over when the range changes. Only 30 single days are dense enough
 * to zoom into. A week and averages per period always fit the screen.
 */
@Composable
fun rememberChartViewport(
    range: TimeRange,
    parentScrollInProgress: () -> Boolean = { false },
): ChartViewport =
    key(range) {
        val canZoom = range == TimeRange.THIRTY_DAYS
        val scrollState = rememberVicoScrollState(scrollEnabled = canZoom)
        val zoomState =
            rememberVicoZoomState(
                zoomEnabled = canZoom,
                initialZoom = Zoom.Content,
                // Floor the zoom-out at whichever is smaller: the content zoom (fits all data) or 1x.
                // For 30 days the content zoom wins, so the initial fit-to-range view is the
                // limit and the axis never reveals empty space or future dates. A bare Zoom.Content
                // floor would be a circular constraint that silently rejects pinch-in gestures.
                minZoom = Zoom.min(Zoom.Content, Zoom.fixed(1f)),
                maxZoom = MAX_ZOOM,
            )
        val currentParentScroll by rememberUpdatedState(parentScrollInProgress)
        remember(scrollState, zoomState) { ChartViewport(scrollState, zoomState) { currentParentScroll() } }
    }
