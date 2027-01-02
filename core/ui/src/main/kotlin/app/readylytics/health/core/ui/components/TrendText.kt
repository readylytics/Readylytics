package app.readylytics.health.core.ui.components

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.model.DisplayBounds
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.common.ChartUtils
import app.readylytics.health.core.ui.common.LocalClock
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.common.rememberPeriodOrdinalLabel
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale

private const val DAY_SKELETON = "EEEMMMd"

/**
 * How a metric's values are written: everywhere in its chart with the same unit and precision.
 * [isSigned] metrics, which are centred on zero, always show their sign. [levelNameRes] is for metrics with
 * their own names for their levels.
 */
@Immutable
data class TrendValueFormat(
    val unit: String,
    val decimalPlaces: Int = 0,
    val isSigned: Boolean = false,
    val levelNameRes: ((Float) -> Int)? = null,
) {
    fun number(value: Number): String {
        if (!isSigned) return unsigned(value)
        val displayed = displayed(value)
        return signOf(displayed, zero = "") + unsigned(displayed.abs())
    }

    /** Difference between the two values as they are displayed, so the numbers on screen always add up. */
    fun signedDifference(
        value: Float,
        reference: Float,
    ): String {
        val difference = displayed(value) - displayed(reference)
        return signOf(difference, zero = "\u00B1") + unsigned(difference.abs())
    }

    private fun unsigned(value: Number): String = String.format(Locale.getDefault(), "%,.${decimalPlaces}f", value)

    private fun signOf(
        value: BigDecimal,
        zero: String,
    ): String =
        when (value.signum()) {
            1 -> "+"
            -1 -> "\u2212"
            else -> zero
        }

    private fun displayed(value: Number): BigDecimal =
        BigDecimal(value.toString()).setScale(decimalPlaces, RoundingMode.HALF_UP)
}

@Composable
internal fun DisplayBounds.text(format: TrendValueFormat): String? {
    val from = lowest?.let(format::number)
    val to = highest?.let(format::number)
    return when {
        from != null && to != null -> {
            val between = if (format.isSigned) R.string.chart_range_between_signed else R.string.chart_range_between
            stringResource(between, from, to)
        }
        from != null -> stringResource(R.string.chart_range_from, from)
        to != null -> stringResource(R.string.chart_range_to, to)
        else -> null
    }
}

/** Names the day or the averaged period of a slot, e.g. "Today", "Wed, Dec 30" or "Aug". */
@Composable
fun rememberSlotNames(slots: TrendSlots): (Int) -> String {
    val granularity = slots.period.granularity
    val zoneId = LocalScoringZone.current
    val clock = LocalClock.current
    val locale = LocalConfiguration.current.locales[0]
    val todayLabel = stringResource(R.string.history_day_today)
    val weekRange = stringResource(R.string.tooltip_week_range)
    val ordinalLabel = rememberPeriodOrdinalLabel(granularity)
    return remember(slots, zoneId, clock, locale, todayLabel, weekRange, ordinalLabel) {
        { slot ->
            val date = ChartUtils.dayOffsetToLocalDate(slots.dayOffsetOf(slot), slots.period.startMs, zoneId)
            when {
                granularity != TrendGranularity.DAILY ->
                    formatTrendTooltipDate(granularity, date, ordinalLabel, weekRange)
                clock != null && date == LocalDate.now(clock.withZone(zoneId)) -> todayLabel
                else -> date.longName(locale)
            }
        }
    }
}

private fun LocalDate.longName(locale: Locale): String =
    format(ChartUtils.getDateFormatter(DateFormat.getBestDateTimePattern(locale, DAY_SKELETON), locale))
