package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.ui.R
import java.time.LocalDate
import java.time.format.TextStyle

const val UNIVERSAL_DAILY_BARS_TAG = "dashboard_metric_daily_bars"

private val MAX_BAR_WIDTH = 34.dp
private val MIN_FILL_HEIGHT = 3.dp
private val MIN_BARS_HEIGHT = 20.dp
private val SELECTED_DOT_RADIUS = 2.5.dp
private const val TRACK_ALPHA = 0.14f
private const val OTHER_DAY_ALPHA = 0.5f
private const val REFERENCE_ALPHA = 0.6f
private const val DIMMED_TEXT_ALPHA = 0.7f
private const val THOUSAND = 1000f

/** Colours of the Daily bars; [dotColor] marks the selected day inside its bar. */
data class DailyBarColors(
    val barColor: Color,
    val dotColor: Color,
    val contentColor: Color,
)

/**
 * How much text surrounds the bars. Narrow cards show one-letter weekdays; wide cards pass [isWide]
 * for short names, "Today" and the value above each bar.
 */
data class DailyBarLabels(
    val isWide: Boolean = false,
    val today: LocalDate? = null,
)

/**
 * One pill per day, filled to the day's value, the selected (last) day highlighted and the
 * reference of [history] as a dashed line across. Days without data stay empty.
 */
@Composable
fun MetricDailyBarsChart(
    history: UniversalMetricHistory?,
    colors: DailyBarColors,
    modifier: Modifier = Modifier,
    labels: DailyBarLabels = DailyBarLabels(),
) {
    if (history == null || !history.canDrawBars) {
        HistoryEmptyState(colors.contentColor, modifier)
        return
    }
    // Large font sizes can leave so little height that day letters would crowd out the bars.
    val dayRowHeight =
        with(LocalDensity.current) {
            MaterialTheme.typography.labelSmall.lineHeight
                .toDp()
        }
    BoxWithConstraints(modifier = modifier) {
        DailyBarsColumn(history, colors, labels, showsDays = maxHeight >= dayRowHeight + MIN_BARS_HEIGHT)
    }
}

@Composable
private fun DailyBarsColumn(
    history: UniversalMetricHistory,
    colors: DailyBarColors,
    labels: DailyBarLabels,
    showsDays: Boolean,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (labels.isWide) {
            DayTextRow(history.values.map { it?.let { value -> compactValue(value) } }, colors.contentColor)
        }
        Canvas(modifier = Modifier.fillMaxWidth().weight(1f).testTag(UNIVERSAL_DAILY_BARS_TAG)) {
            drawDailyBars(history, colors)
        }
        history.endDate?.takeIf { showsDays }?.let { endDate ->
            DayTextRow(
                texts = dayNames(endDate, history.values.size, labels),
                contentColor = colors.contentColor,
                // One-letter weekdays are noise to a screen reader; the card describes the chart.
                modifier = if (labels.isWide) Modifier else Modifier.clearAndSetSemantics {},
            )
        }
    }
}

private fun DrawScope.drawDailyBars(
    history: UniversalMetricHistory,
    colors: DailyBarColors,
) {
    val geometry = dailyBarGeometry(history, size, MAX_BAR_WIDTH.toPx(), MIN_FILL_HEIGHT.toPx())
    // Large font scales can leave no room for the chart.
    if (size.height <= MIN_FILL_HEIGHT.toPx()) return
    var selectedBar: Path? = null
    geometry.tracks.forEachIndexed { index, track ->
        val isSelected = index == geometry.tracks.lastIndex
        val outline = Path().apply { addRoundRect(track.toPill()) }
        drawPath(outline, colors.contentColor.copy(alpha = TRACK_ALPHA))
        geometry.fills[index]?.let { fill ->
            val color = if (isSelected) colors.barColor else colors.barColor.copy(alpha = OTHER_DAY_ALPHA)
            val shape = fillShape(fill)
            clipPath(outline) { drawPath(shape, color) }
            if (isSelected) {
                drawSelectedDot(fill, colors.dotColor)
                selectedBar = Path.combine(PathOperation.Intersect, outline, shape)
            }
        }
    }
    drawReferenceLine(geometry.reference, colors.contentColor.copy(alpha = REFERENCE_ALPHA))
    // The highlighted bar can have the line's own colour, so the line is redrawn across it.
    selectedBar?.let { bar -> clipPath(bar) { drawReferenceLine(geometry.reference, colors.dotColor) } }
}

// A fill standing on the bottom is rounded only at its top: the track's own outline rounds its foot.
private fun DrawScope.fillShape(fill: Rect): Path {
    val standsOnBottom = fill.bottom >= size.height
    val pill = if (standsOnBottom) fill.copy(bottom = fill.bottom + fill.width) else fill
    return Path().apply { addRoundRect(pill.toPill()) }
}

private fun DrawScope.drawSelectedDot(
    fill: Rect,
    color: Color,
) {
    val radius = SELECTED_DOT_RADIUS.toPx()
    if (fill.height < 2 * radius) return
    val inset = minOf(fill.width / 2f, fill.height / 2f)
    drawCircle(color, radius, Offset(fill.center.x, fill.bottom - inset))
}

private fun Rect.toPill(): RoundRect = RoundRect(this, CornerRadius(minOf(width, height) / 2f))

// Equal weights line each text up with its bar, which sits centred in an equal share of the width.
@Composable
private fun DayTextRow(
    texts: List<String?>,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth()) {
        texts.forEachIndexed { index, text ->
            val isSelected = index == texts.lastIndex
            Text(
                text = text.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                color = if (isSelected) contentColor else contentColor.copy(alpha = DIMMED_TEXT_ALPHA),
                textAlign = TextAlign.Center,
                maxLines = 1,
                // At large font sizes "Today" is a little wider than its bar; let it overhang.
                softWrap = false,
                overflow = TextOverflow.Visible,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun dayNames(
    endDate: LocalDate,
    count: Int,
    labels: DailyBarLabels,
): List<String> {
    val todayName = stringResource(R.string.history_day_today)
    val locale = LocalLocale.current.platformLocale
    val style = if (labels.isWide) TextStyle.SHORT else TextStyle.NARROW
    return (count - 1 downTo 0).map { daysBack ->
        val day = endDate.minusDays(daysBack.toLong())
        if (labels.isWide && day == labels.today) {
            todayName
        } else {
            day.dayOfWeek.getDisplayName(style, locale)
        }
    }
}

@Composable
private fun compactValue(value: Float): String =
    if (value >= THOUSAND) {
        stringResource(R.string.history_thousands_format, value / THOUSAND)
    } else {
        value.toInt().toString()
    }
