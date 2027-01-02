package app.readylytics.health.core.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.CartesianMeasuringContext
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.BaseAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.common.Insets
import kotlin.math.ceil
import kotlin.math.roundToInt

private val VALUE_LABEL_WIDTH = 38.sp
private val VALUE_LABEL_GAP = 8.dp
private val DATE_LABEL_GAP = 8.dp
private const val ZERO_WIDTH_SPACE = '\u200B'
private val WholeNumberFormatter = CartesianValueFormatter { _, value, _ -> value.roundToInt().toString() }

/** Axes of one panel. Only the lowest of several stacked panels needs the [date] axis. */
class TrendPanelAxes(
    val value: VerticalAxis<Axis.Position.Vertical.Start>,
    val date: HorizontalAxis<Axis.Position.Horizontal.Bottom>? = null,
)

/**
 * Value axis with one label and, if [hasGuidelines], one hairline per tick. Every trend chart reserves
 * the same width for it, so the plots of stacked panels start at the same place.
 */
@Composable
fun rememberTrendValueAxis(
    ticks: List<Double>,
    valueFormatter: CartesianValueFormatter = WholeNumberFormatter,
    hasGuidelines: Boolean = true,
): VerticalAxis<Axis.Position.Vertical.Start> {
    val minWidth = with(LocalDensity.current) { VALUE_LABEL_WIDTH.toDp() } + VALUE_LABEL_GAP
    return VerticalAxis.rememberStart(
        line = null,
        label = ChartDefaults.labelTextComponent(Insets(end = VALUE_LABEL_GAP)),
        valueFormatter = valueFormatter,
        tick = null,
        tickLength = 0.dp,
        guideline = if (hasGuidelines) ChartDefaults.guidelineComponent() else null,
        itemPlacer = remember(ticks) { FixedTickPlacer(ticks) },
        size = remember(minWidth) { BaseAxis.Size.Auto(min = minWidth) },
    )
}

/** Date axis of a trend chart. The focused day's label stands out. */
@Composable
fun rememberTrendDateAxis(
    slots: TrendSlots,
    selection: TrendSelection,
): HorizontalAxis<Axis.Position.Horizontal.Bottom> {
    val valueFormatter = ChartDefaults.rememberSlotFormatter(slots)
    val focusColor = MaterialTheme.colorScheme.onSurface
    return rememberBottomAxis(
        itemPlacer = ChartDefaults.rememberSlotItemPlacer(slots),
        valueFormatter =
            remember(valueFormatter, selection, focusColor) {
                focusedLabelFormatter(valueFormatter, selection, focusColor)
            },
    )
}

/** Axis below the plot, without line, ticks or guidelines. [title] names what it counts, if the labels do not. */
@Composable
fun rememberBottomAxis(
    itemPlacer: HorizontalAxis.ItemPlacer,
    valueFormatter: CartesianValueFormatter = WholeNumberFormatter,
    title: String? = null,
): HorizontalAxis<Axis.Position.Horizontal.Bottom> =
    HorizontalAxis.rememberBottom(
        line = null,
        label = ChartDefaults.labelTextComponent(Insets(top = DATE_LABEL_GAP)),
        valueFormatter = valueFormatter,
        tick = null,
        tickLength = 0.dp,
        guideline = null,
        itemPlacer = itemPlacer,
        title = { title },
        titleComponent = ChartDefaults.labelTextComponent(),
    )

private fun focusedLabelFormatter(
    base: CartesianValueFormatter,
    selection: TrendSelection,
    focusColor: Color,
): CartesianValueFormatter =
    CartesianValueFormatter { context, value, position ->
        val label = base.format(context, value, position)
        if (value.roundToInt() != selection.focusedSlot) {
            label
        } else {
            focusedLabel(label, focusColor)
        }
    }

/** Ends in an invisible character: Vico caches measured labels by their text alone, whatever their style. */
internal fun focusedLabel(
    label: CharSequence,
    color: Color,
): AnnotatedString =
    buildAnnotatedString {
        withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(label) }
        append(ZERO_WIDTH_SPACE)
    }

/** Places exactly [ticks], or every second, third, … of them while the labels are too tall for all. */
private class FixedTickPlacer(
    private val ticks: List<Double>,
) : VerticalAxis.ItemPlacer by VerticalAxis.ItemPlacer.count() {
    override fun getLabelValues(
        context: CartesianDrawingContext,
        axisHeight: Float,
        maxLabelHeight: Float,
        position: Axis.Position.Vertical,
    ): List<Double> = ticksFitting(axisHeight, maxLabelHeight)

    override fun getWidthMeasurementLabelValues(
        context: CartesianMeasuringContext,
        axisHeight: Float,
        maxLabelHeight: Float,
        position: Axis.Position.Vertical,
    ): List<Double> = ticks

    override fun getHeightMeasurementLabelValues(
        context: CartesianMeasuringContext,
        position: Axis.Position.Vertical,
    ): List<Double> = ticks

    override fun getLineValues(
        context: CartesianDrawingContext,
        axisHeight: Float,
        maxLabelHeight: Float,
        position: Axis.Position.Vertical,
    ): List<Double> = ticksFitting(axisHeight, maxLabelHeight)

    private fun ticksFitting(
        axisHeight: Float,
        labelHeight: Float,
    ): List<Double> {
        val capacity = if (labelHeight > 0f) (axisHeight / labelHeight).toInt().coerceAtLeast(1) else ticks.size
        val step = ceil(ticks.size / capacity.toFloat()).toInt().coerceAtLeast(1)
        return ticks.filterIndexed { index, _ -> index % step == 0 }
    }
}
