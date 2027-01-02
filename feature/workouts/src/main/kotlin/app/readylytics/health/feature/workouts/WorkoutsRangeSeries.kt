package app.readylytics.health.feature.workouts

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.LoadSourceSelector
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.util.toLocalDateIn
import app.readylytics.health.core.scoring.domain.scoring.ScoringCalculator
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.aggregateByRange
import app.readylytics.health.core.ui.common.padBucketsToRange
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Per-day TRIMP maps, the displayed day midnights, and the CTL/ATL EMA series. */
internal fun buildRangeContext(
    scoringCalculator: ScoringCalculator,
    trimpSummaries: List<DailySummary>,
    prefs: UserPreferences,
    range: TimeRange,
    selectedDate: LocalDate,
    zoneId: ZoneId,
): RangeContext {
    val displayStartDayDate = selectedDate.minusDays(range.days.toLong() - 1)
    val displayStartDayMs =
        displayStartDayDate
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
    val trimpByDate: Map<LocalDate, Float> =
        trimpSummaries.associate { summary ->
            summary.date to
                (LoadSourceSelector.selectTrimp(summary, prefs.strainLoadSourceMode) ?: 0f)
        }

    val trimpByDay: Map<Long, Float> =
        trimpSummaries.associate { summary ->
            val dayMs =
                summary.date
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
            dayMs to (trimpByDate[summary.date] ?: 0f)
        }

    val displayDayMidnights =
        buildList<Long> {
            var current = displayStartDayDate
            val end = selectedDate
            while (!current.isAfter(end)) {
                add(current.atStartOfDay(zoneId).toInstant().toEpochMilli())
                current = current.plusDays(1)
            }
        }

    val ctlSeries =
        scoringCalculator.computeCtlEmaSeries(
            trimpByDate,
            displayStartDayDate,
            selectedDate,
        )
    val atlSeries =
        scoringCalculator.computeAtlEmaSeries(
            trimpByDate,
            displayStartDayDate,
            selectedDate,
        )
    val ctlWorkoutSeries =
        trimpSummaries.mapNotNull { summary -> summary.ctlWorkoutOnly?.let { summary.date to it } }.toMap()
    val atlWorkoutSeries =
        trimpSummaries.mapNotNull { summary -> summary.atlWorkoutOnly?.let { summary.date to it } }.toMap()

    return RangeContext(
        displayStartDayDate,
        displayStartDayMs,
        trimpByDate,
        trimpByDay,
        displayDayMidnights,
        ctlSeries,
        atlSeries,
        ctlWorkoutSeries,
        atlWorkoutSeries,
    )
}

internal data class RangeContext(
    val displayStartDayDate: LocalDate,
    val displayStartDayMs: Long,
    val trimpByDate: Map<LocalDate, Float>,
    val trimpByDay: Map<Long, Float>,
    val displayDayMidnights: List<Long>,
    val ctlSeries: Map<LocalDate, Float>,
    val atlSeries: Map<LocalDate, Float>,
    val ctlWorkoutSeries: Map<LocalDate, Float>,
    val atlWorkoutSeries: Map<LocalDate, Float>,
)

/** Daily TRIMP, strain-ratio and TSB series for the displayed range. */
internal fun buildDailySeries(
    calculators: WorkoutsScoringCalculators,
    ctx: RangeContext,
    earliestLocalDate: LocalDate?,
    zoneId: ZoneId,
): Triple<List<DailyDataPoint>, List<DailyDataPoint>, List<DailyDataPoint>> {
    val (scoringCalculator, trainingStressBalanceCalculator) = calculators
    val dailyTrimp = mutableListOf<DailyDataPoint>()
    val dailyStrainRatio = mutableListOf<DailyDataPoint>()
    val dailyTsb = mutableListOf<DailyDataPoint>()

    val displayDayMidnights = ctx.displayDayMidnights
    val trimpByDay = ctx.trimpByDay
    val ctlSeries = ctx.ctlSeries
    val atlSeries = ctx.atlSeries
    val ctlWorkoutSeries = ctx.ctlWorkoutSeries
    val atlWorkoutSeries = ctx.atlWorkoutSeries

    displayDayMidnights.forEachIndexed { i, dayMidnight ->
        val trimp = trimpByDay[dayMidnight]
        dailyTrimp.add(
            DailyDataPoint(
                dayOffset = i,
                value =
                    if (trimp != null &&
                        trimp > 0f
                    ) {
                        trimp
                    } else {
                        null
                    },
            ),
        )

        val currentDayDate = dayMidnight.toLocalDateIn(zoneId)

        val dataTenureDays =
            if (earliestLocalDate != null) {
                ChronoUnit.DAYS.between(earliestLocalDate, currentDayDate).toInt() + 1
            } else {
                0
            }

        val ctl = ctlSeries[currentDayDate] ?: 0f
        val atl = atlSeries[currentDayDate] ?: 0f

        val sr =
            if (dataTenureDays >= 7) {
                scoringCalculator.computeStrainRatio(atl, ctl)
            } else {
                null
            }
        dailyStrainRatio.add(DailyDataPoint(dayOffset = i, value = sr))

        val ctlWorkout = ctlWorkoutSeries[currentDayDate]
        val atlWorkout = atlWorkoutSeries[currentDayDate]

        val tsb =
            if (dataTenureDays >= 7 && ctlWorkout != null && atlWorkout != null) {
                trainingStressBalanceCalculator.calculate(ctlWorkout, atlWorkout)?.value
            } else {
                null
            }
        dailyTsb.add(DailyDataPoint(dayOffset = i, value = tsb))
    }
    return Triple(dailyTrimp, dailyStrainRatio, dailyTsb)
}

/** Buckets and pads both daily series for the selected range. */
internal fun buildPaddedSeries(
    dailyTrimp: List<DailyDataPoint>,
    dailyStrainRatio: List<DailyDataPoint>,
    dailyTsb: List<DailyDataPoint>,
    range: TimeRange,
    displayStartDayDate: LocalDate,
    selectedDate: LocalDate,
): PaddedSeries {
    val trimpForAggregation = dailyTrimp.map { it.copy(value = it.value ?: 0f) }
    val (bucketedTrimp, trimpSummary) =
        trimpForAggregation
            .aggregateByRange(range.granularity, displayStartDayDate, selectedDate, range.days)
    val (bucketedStrainRatio, strainSummary) =
        dailyStrainRatio
            .aggregateByRange(
                range.granularity,
                displayStartDayDate,
                selectedDate,
                range.days,
                valueDecimalPlaces = 2,
            )
    val (bucketedTsb, _) =
        dailyTsb
            .aggregateByRange(
                range.granularity,
                displayStartDayDate,
                selectedDate,
                range.days,
                valueDecimalPlaces = 2,
            )

    val paddedTrimp =
        bucketedTrimp.padBucketsToRange(
            range.granularity,
            displayStartDayDate,
            selectedDate,
        )
    val paddedStrain =
        bucketedStrainRatio.padBucketsToRange(
            range.granularity,
            displayStartDayDate,
            selectedDate,
        )
    val paddedTsb =
        bucketedTsb.padBucketsToRange(
            range.granularity,
            displayStartDayDate,
            selectedDate,
        )
    return PaddedSeries(paddedTrimp, paddedStrain, paddedTsb, trimpSummary, strainSummary)
}

internal data class PaddedSeries(
    val paddedTrimp: List<DailyDataPoint>,
    val paddedStrain: List<DailyDataPoint>,
    val paddedTsb: List<DailyDataPoint>,
    val trimpSummary: PeriodAverageSummary?,
    val strainSummary: PeriodAverageSummary?,
)
