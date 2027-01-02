package app.readylytics.health.core.ui.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.model.domain.model.MetricStatus
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.CartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.CartesianLayerPadding
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.LineComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import kotlin.math.roundToInt

private val X_SPACING = 38.dp
private val COLUMN_WIDTH = 19.dp
private val EDGE_PADDING = 10.dp
private val WEEK_LINE_WIDTH = 4.dp
private val LONG_RANGE_LINE_WIDTH = 3.dp
private const val DARK_MUTING = 0.45f
private const val LIGHT_MUTING = 0.27f
private const val DARK_LUMINANCE = 0.5f

/**
 * A chart layer with the padding that makes it measure like every other trend layer, so the days of
 * stacked panels sit exactly below each other at any zoom.
 */
@Immutable
class TrendLayer internal constructor(
    internal val layer: CartesianLayer<*>,
    private val padding: CartesianLayerPadding,
) {
    internal val paddingProvider: (ExtraStore) -> CartesianLayerPadding = { padding }
}

private val LinePadding =
    CartesianLayerPadding(
        scalableStart = COLUMN_WIDTH / 2,
        scalableEnd = COLUMN_WIDTH / 2,
        unscalableStart = EDGE_PADDING,
        unscalableEnd = EDGE_PADDING,
    )

// Vico already reserves half a column at each end.
private val ColumnPadding = CartesianLayerPadding(unscalableStart = EDGE_PADDING, unscalableEnd = EDGE_PADDING)

/** A single trend line with its marks. */
@Composable
fun rememberTrendLineLayer(
    markStyle: TrendMarkStyle,
    selection: TrendSelection,
    attention: Map<Int, MetricStatus>,
    range: CartesianLayerRangeProvider,
): TrendLayer {
    val stroke =
        remember(markStyle.marksEachValue) {
            solidStroke(if (markStyle.marksEachValue) WEEK_LINE_WIDTH else LONG_RANGE_LINE_WIDTH)
        }
    val line =
        rememberChartLine(
            color = markStyle.lineColor,
            pointProvider = rememberTrendMarks(markStyle, selection, attention),
            stroke = stroke,
        )
    val layer =
        rememberLineCartesianLayer(
            lineProvider = remember(line) { LineCartesianLayer.LineProvider.series(line) },
            pointSpacing = X_SPACING,
            rangeProvider = range,
        )
    return remember(layer) { TrendLayer(layer, LinePadding) }
}

/** Columns standing on the axis, one per day; the focused one stands out. */
@Composable
fun rememberTrendColumnLayer(
    selection: TrendSelection,
    range: CartesianLayerRangeProvider,
): TrendLayer = rememberFocusColumnLayer(selection, range, visibleSeries = 0, attention = emptyMap())

/**
 * Capsules between two values, e.g. from falling asleep to waking up. The model needs two stacked series:
 * the lower value, which stays invisible, and the span above it.
 */
@Composable
fun rememberRangeCapsuleLayer(
    selection: TrendSelection,
    range: CartesianLayerRangeProvider,
    attention: Map<Int, MetricStatus> = emptyMap(),
): TrendLayer = rememberFocusColumnLayer(selection, range, visibleSeries = 1, attention = attention)

@Composable
private fun rememberFocusColumnLayer(
    selection: TrendSelection,
    range: CartesianLayerRangeProvider,
    visibleSeries: Int,
    attention: Map<Int, MetricStatus>,
): TrendLayer {
    val colors =
        ColumnColors(
            focused = MaterialTheme.colorScheme.primary,
            resting = MaterialTheme.colorScheme.restingColumnColor(),
            warning = MetricStatus.WARNING.contentColor(),
            poor = MetricStatus.POOR.contentColor(),
        )
    val columns =
        remember(selection, attention, colors, visibleSeries) {
            FocusColumns(selection, attention, colors, visibleSeries)
        }
    val layer =
        rememberColumnCartesianLayer(
            columnProvider = columns,
            columnCollectionSpacing = X_SPACING - COLUMN_WIDTH,
            mergeMode = { ColumnCartesianLayer.MergeMode.Stacked },
            rangeProvider = range,
        )
    return remember(layer) { TrendLayer(layer, ColumnPadding) }
}

/** Muted enough for the focused column to lead, while keeping 3:1 contrast with the card. */
internal fun ColorScheme.restingColumnColor(): Color {
    val isDark = cardContainer.luminance() < DARK_LUMINANCE
    return lerp(primary, cardContainer, if (isDark) DARK_MUTING else LIGHT_MUTING)
}

private data class ColumnColors(
    val focused: Color,
    val resting: Color,
    val warning: Color,
    val poor: Color,
)

private class FocusColumns(
    private val selection: TrendSelection,
    private val attention: Map<Int, MetricStatus>,
    colors: ColumnColors,
    private val visibleSeries: Int,
) : ColumnCartesianLayer.ColumnProvider {
    private val focused = capsule(colors.focused)
    private val resting = capsule(colors.resting)
    private val warning = capsule(colors.warning)
    private val poor = capsule(colors.poor)
    private val spacer = capsule(Color.Transparent)

    override fun getColumn(
        entry: ColumnCartesianLayerModel.Entry,
        extraStore: ExtraStore,
    ): LineComponent {
        if (entry.seriesIndex != visibleSeries) return spacer
        val slot = entry.x.roundToInt()
        return when (attention[slot]) {
            MetricStatus.WARNING -> warning
            MetricStatus.POOR -> poor
            else -> if (slot == selection.focusedSlot) focused else resting
        }
    }

    override fun getWidestSeriesColumn(
        seriesKey: Any,
        seriesIndex: Int,
        extraStore: ExtraStore,
    ): LineComponent = resting
}

private fun capsule(color: Color): LineComponent =
    LineComponent(fill = Fill(color), thickness = COLUMN_WIDTH, shape = CircleShape)
