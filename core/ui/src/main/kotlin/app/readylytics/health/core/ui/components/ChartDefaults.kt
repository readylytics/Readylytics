package app.readylytics.health.core.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.ui.common.ChartUtils
import app.readylytics.health.core.ui.common.DateFormatUtils
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.common.periodLabelFor
import app.readylytics.health.core.ui.common.rememberPeriodOrdinalLabel
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.component.LineComponent
import com.patrykandpatrick.vico.compose.common.component.TextComponent
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import java.time.ZoneId
import kotlin.math.roundToInt

object ChartDefaults {
    /**
     * Maximum number of x-axis ticks rendered on the 360D (EIGHT_WEEK) range. Capping keeps the dense
     * 8-week labels from crowding into truncation; surplus periods are dropped via an evenly-spaced
     * subsample (see [subsampleTicks]). 180D (MONTHLY) is intentionally NOT capped so every month is
     * labelled.
     */
    const val MAX_X_AXIS_TICKS: Int = 4

    private const val SHORT_WEEKDAY_PATTERN = "EEE"
    private const val NARROW_WEEKDAY_PATTERN = "EEEEE"

    /** Above this font scale seven short weekdays no longer fit next to each other. */
    private const val LARGE_FONT_SCALE = 1.3f

    /**
     * X-axis labels of a trend chart. Daily charts delegate to the zoom-aware [DayOffsetTickCalculator];
     * averages get one label per period, capped to [MAX_X_AXIS_TICKS] on the 360D (EIGHT_WEEK) range.
     */
    @Composable
    internal fun rememberSlotItemPlacer(slots: TrendSlots): HorizontalAxis.ItemPlacer =
        remember(slots) {
            val granularity = slots.period.granularity
            itemPlacerForRangeDays(
                rangeDays = slots.period.days,
                pointOffsets = if (granularity == TrendGranularity.DAILY) emptyList() else List(slots.count) { it },
                maxTicks = if (granularity == TrendGranularity.EIGHT_WEEK) MAX_X_AXIS_TICKS else Int.MAX_VALUE,
            )
        }

    @Composable
    fun labelTextComponent(margins: Insets = Insets.Zero): TextComponent =
        rememberTextComponent(
            style = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            margins = margins,
        )

    @Composable
    fun guidelineComponent(): LineComponent =
        rememberLineComponent(
            fill = Fill(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)),
            thickness = 1.dp,
        )

    /**
     * Weekdays for one week, dates for longer daily ranges, and the name of the month or week for
     * averages per period.
     */
    @Composable
    internal fun rememberSlotFormatter(slots: TrendSlots): CartesianValueFormatter {
        val period = slots.period
        val zoneId = LocalScoringZone.current
        if (period.granularity == TrendGranularity.DAILY) return rememberDayFormatter(period, zoneId)
        // Resolved outside remember{} so the formatter lambda can capture it; resource strings
        // must never be built as Kotlin literals.
        val ordinalLabel = rememberPeriodOrdinalLabel(period.granularity)
        return remember(slots, zoneId, ordinalLabel) {
            CartesianValueFormatter { _, value, _ ->
                val dayOffset = slots.dayOffsetOf(value.roundToInt())
                val date = ChartUtils.dayOffsetToLocalDate(dayOffset, period.startMs, zoneId)
                periodLabelFor(period.granularity, date, ordinalLabel)
            }
        }
    }

    @Composable
    private fun rememberDayFormatter(
        period: TrendPeriod,
        zoneId: ZoneId,
    ): CartesianValueFormatter {
        val hasLargeText = LocalDensity.current.fontScale > LARGE_FONT_SCALE
        val pattern =
            when {
                !period.isWeek -> DateFormatUtils.DATE_FORMAT_SHORT
                hasLargeText -> NARROW_WEEKDAY_PATTERN
                else -> SHORT_WEEKDAY_PATTERN
            }
        return remember(period.startMs, zoneId, pattern) {
            val labels = DayOffsetLabelCache(period.startMs, zoneId, pattern = pattern)
            CartesianValueFormatter { _, value, _ -> labels.label(value) }
        }
    }

    /**
     * The returned placer is stateful: the daily branch owns a [DayOffsetTickCalculator] holding
     * per-instance candidate and single-entry result caches. Callers must scope it to a single chart
     * via `remember(rangeDays, pointOffsets) { ChartDefaults.itemPlacerForRangeDays(...) }` —
     * constructing it inline on every recomposition silently discards the caching (no test failure,
     * no visual difference, just the optimization evaporating).
     *
     * [maxTicks] caps the number of bucketed x-axis ticks. When the visible tick list exceeds it,
     * the list is subsampled evenly (first and last preserved) so labels never crowd into truncation
     * on dense ranges like 360D. DAILY charts ignore it (they already own zoom-aware spacing).
     */
    fun itemPlacerForRangeDays(
        rangeDays: Int,
        pointOffsets: List<Int> = emptyList(),
        maxTicks: Int = Int.MAX_VALUE,
    ): HorizontalAxis.ItemPlacer {
        val basePlacer =
            HorizontalAxis.ItemPlacer.aligned(
                spacing = { 1 },
                addExtremeLabelPadding = true,
            )

        // Per-instance caches are safe here: Vico measures and draws on a single thread, this placer
        // is scoped to one chart via remember(rangeDays, pointOffsets) at every call site, and Vico
        // only iterates the returned list (HorizontalAxis.kt:184-185 and :294-295 in Vico 3.2.3) --
        // it never mutates it, so handing the same cached instance to getLabelValues, getLineValues,
        // and consecutive frames is safe. A single frame asks three times with the same visible range.
        // The bucketed branch has no cache: its point-offset list is already the tick list.
        val dailyTicks = if (pointOffsets.isEmpty()) DayOffsetTickCalculator(rangeDays) else null
        val pointTicks =
            if (pointOffsets.isEmpty()) {
                null
            } else {
                pointOffsets.sorted().distinct().map { it.toDouble() }
            }

        fun bounded(visibleTicks: List<Double>): List<Double> =
            if (pointTicks == null || visibleTicks.size <= maxTicks) {
                visibleTicks
            } else {
                subsampleTicks(visibleTicks, maxTicks)
            }

        return object : HorizontalAxis.ItemPlacer by basePlacer {
            override fun getLabelValues(
                context: CartesianDrawingContext,
                visibleXRange: ClosedFloatingPointRange<Double>,
                fullXRange: ClosedFloatingPointRange<Double>,
                maxLabelWidth: Float,
            ): List<Double> =
                if (pointTicks != null) {
                    bounded(pointTicks.filter { it in visibleXRange })
                } else {
                    requireNotNull(dailyTicks).values(visibleXRange)
                }

            override fun getLineValues(
                context: CartesianDrawingContext,
                visibleXRange: ClosedFloatingPointRange<Double>,
                fullXRange: ClosedFloatingPointRange<Double>,
                maxLabelWidth: Float,
            ): List<Double> =
                if (pointTicks != null) {
                    bounded(pointTicks.filter { it in visibleXRange })
                } else {
                    requireNotNull(dailyTicks).values(visibleXRange)
                }
        }
    }

    /**
     * Caps [ticks] to [maxTicks] by distributing them evenly across the span in *value* (day-offset)
     * space, always preserving the first and last so the axis keeps its start/end anchors. Input must
     * be sorted ascending; when [ticks] already fits within the cap it is returned unchanged.
     *
     * Distributing by value (not by index) matters because bucket midpoints are not uniformly
     * spaced — EIGHT_WEEK octads can be 56 or 35 days long — so an index-based subsample would leave
     * visibly uneven gaps. Rounded to whole day offsets so labels map to clean dates.
     */
    internal fun subsampleTicks(
        ticks: List<Double>,
        maxTicks: Int,
    ): List<Double> {
        if (ticks.size <= maxTicks) return ticks
        val step = (ticks.last() - ticks.first()) / (maxTicks - 1)
        return List(maxTicks) { index -> (ticks.first() + index * step).roundToInt().toDouble() }
    }
}
