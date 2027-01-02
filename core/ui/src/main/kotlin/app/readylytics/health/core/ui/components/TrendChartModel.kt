package app.readylytics.health.core.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.model.BucketZoneBands
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary

/**
 * Health zones of a metric. [perBucket] holds the zones of each period when they follow a baseline;
 * [bands] then only judge days too new to have their own.
 */
@Immutable
data class TrendZones(
    val basis: NormalRangeBasis,
    val bands: List<ZoneBand>,
    val perBucket: List<BucketZoneBands> = emptyList(),
) {
    fun bandsAt(dayOffset: Int): List<ZoneBand> =
        perBucket.firstOrNull { dayOffset in it.startDayOffset until it.endDayOffset }?.bands
            ?: bands.takeIf { perBucket.isEmpty() || dayOffset >= perBucket.last().endDayOffset }.orEmpty()
}

/** What the values are compared with. */
enum class ReferenceKind(
    @param:StringRes val labelRes: Int,
    @param:StringRes val deltaRes: Int,
) {
    BASELINE(R.string.label_baseline, R.string.chart_delta_baseline),
    AVERAGE(R.string.label_average, R.string.chart_delta_average),
    GOAL(R.string.chart_reference_goal, R.string.chart_delta_goal),
    NORMAL_LIMIT(R.string.label_normal_limit, R.string.chart_delta_normal_limit),
}

/**
 * The line the values are compared with: [perPeriod] when it changes over time, [value] otherwise and
 * for days too new to have their own.
 * [unavailableLabel] explains a reference that does not exist yet, e.g. "Calibrating".
 */
@Immutable
data class TrendReference(
    val kind: ReferenceKind,
    val value: Float?,
    val perPeriod: List<DailyDataPoint> = emptyList(),
    val unavailableLabel: String? = null,
) {
    fun valueAt(dayOffset: Int): Float? =
        perPeriod.firstOrNull { it.dayOffset == dayOffset }?.value
            ?: value.takeIf { perPeriod.isEmpty() || dayOffset > perPeriod.last().dayOffset }
}

/** One metric over one period, with everything it is judged by. */
@Immutable
data class TrendChartData(
    val points: List<DailyDataPoint>,
    val period: TrendPeriod,
    val reference: TrendReference? = null,
    val zones: TrendZones? = null,
    val summary: PeriodAverageSummary? = null,
    /** Values the axis includes even when no reading is near them. */
    val alwaysShown: ClosedFloatingPointRange<Double>? = null,
)
