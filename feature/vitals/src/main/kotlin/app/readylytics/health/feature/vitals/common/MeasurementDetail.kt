package app.readylytics.health.feature.vitals.common

import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.scoring.domain.calculation.DailyAverage
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.UiText
import app.readylytics.health.core.ui.common.aggregateByRange
import java.time.LocalDate
import java.time.ZoneId
import app.readylytics.health.core.ui.R as CoreUiR

// Shared by the weight, body fat and blood pressure detail screens: a range of readings shown as a
// trend chart plus a paged history.

/** What a measurement detail screen has been asked to show. */
internal data class MeasurementDetailRequest(
    val range: TimeRange,
    val date: LocalDate,
    val page: Int,
    val prefs: UserPreferences,
) {
    val zoneId: ZoneId = prefs.scoringZone()
    val startDate: LocalDate = date.minusDays((range.days - 1).toLong())
    val startMs: Long = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
    val endMs: Long =
        date
            .plusDays(1)
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()

    fun showsSamePeriodAs(other: MeasurementDetailRequest): Boolean = range == other.range && date == other.date
}

internal data class HistoryPage(
    val number: Int,
    val total: Int,
) {
    val offset: Int = (number - 1) * SIZE

    companion object {
        const val SIZE = 10

        /** Clamps [requested] to the pages that [recordCount] records fill; there is always at least one. */
        fun of(
            requested: Int,
            recordCount: Int,
        ): HistoryPage {
            val total = maxOf(1, (recordCount + SIZE - 1) / SIZE)
            return HistoryPage(number = requested.coerceIn(1, total), total = total)
        }
    }
}

internal data class MeasurementTrend(
    val points: List<DailyDataPoint>,
    val summary: PeriodAverageSummary?,
)

/** Turns daily averages into chart points: one per day for short ranges, one per period for long ones. */
internal fun List<DailyAverage>.toTrend(
    request: MeasurementDetailRequest,
    valueDecimalPlaces: Int,
    toDisplayUnit: (Float) -> Float = { it },
): MeasurementTrend {
    val (points, summary) =
        map { DailyDataPoint(it.dayOffset, toDisplayUnit(it.average)) }
            .aggregateByRange(
                granularity = request.range.granularity,
                startDate = request.startDate,
                endDate = request.date,
                rangeDays = request.range.days,
                valueDecimalPlaces = valueDecimalPlaces,
            )
    return MeasurementTrend(points = points, summary = summary)
}

/** "↑ 0.4 kg"-style text for the change since the previous reading. [amount] is the part after the arrow. */
internal fun changeSincePrevious(
    difference: Float,
    amount: String,
    unitRes: Int,
): UiText {
    val arrowRes =
        when {
            difference > 0f -> CoreUiR.string.delta_up
            difference < 0f -> CoreUiR.string.delta_down
            else -> return UiText.StringRes(CoreUiR.string.delta_no_change)
        }
    return UiText.Compound(
        listOf(UiText.StringRes(arrowRes), UiText.RawString(amount), UiText.StringRes(unitRes)),
    )
}
