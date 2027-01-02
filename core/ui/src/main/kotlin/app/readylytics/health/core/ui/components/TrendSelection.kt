package app.readylytics.health.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerVisibilityListener
import kotlin.math.roundToInt

/**
 * The slot a trend chart points at: the one the finger picked, otherwise the latest one.
 *
 * Marks, columns, axis labels and the header read it where they draw, so scrubbing redraws them
 * without recomposing or rebuilding the chart. Panels that share one instance select together.
 */
@Stable
class TrendSelection(
    val latestSlot: Int?,
) {
    var selectedSlot: Int? by mutableStateOf(null)
        private set

    val focusedSlot: Int? get() = selectedSlot ?: latestSlot

    /** Feeds the chart's touch targets into this selection. */
    val listener: CartesianMarkerVisibilityListener =
        object : CartesianMarkerVisibilityListener {
            override fun onShown(
                marker: CartesianMarker,
                targets: List<CartesianMarker.Target>,
            ) = select(targets)

            override fun onUpdated(
                marker: CartesianMarker,
                targets: List<CartesianMarker.Target>,
            ) = select(targets)

            // onHidden is not overridden: the selection outlives the finger so it can be read at leisure.
        }

    fun select(slot: Int) {
        selectedSlot = slot
    }

    fun clear() {
        selectedSlot = null
    }

    private fun select(targets: List<CartesianMarker.Target>) {
        targets.firstOrNull()?.let { select(it.x.roundToInt()) }
    }
}

/** Remembers a selection that starts over with new [data] and ends when the chart or the page scrolls. */
@Composable
fun rememberTrendSelection(
    latestSlot: Int?,
    data: Any?,
    viewport: ChartViewport,
): TrendSelection {
    val selection = remember(latestSlot, data) { TrendSelection(latestSlot) }
    AutoDismissChartSelection(viewport.scrollState, viewport.parentScrollInProgress, selection::clear)
    return selection
}
