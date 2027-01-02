package app.readylytics.health.feature.vitals.overview

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.model.BodyTemperatureAssessment
import app.readylytics.health.core.model.domain.model.BucketZoneBands
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailyMetricsMapper
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.PersonalBaselineAssessment
import app.readylytics.health.core.model.domain.model.Spo2Assessment
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.model.domain.model.assessBodyTemperature
import app.readylytics.health.core.model.domain.model.assessHrv
import app.readylytics.health.core.model.domain.model.assessRhr
import app.readylytics.health.core.model.domain.model.assessSpo2
import app.readylytics.health.core.model.domain.model.hrvZoneBandsForBaseline
import app.readylytics.health.core.model.domain.model.rhrZoneBandsForBaseline
import app.readylytics.health.core.model.domain.preferences.UnitSystem
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.util.UnitConverter
import app.readylytics.health.core.scoring.domain.cardio.CooperNormsClassifier
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.common.aggregateByRange
import app.readylytics.health.core.ui.common.bucketBy
import app.readylytics.health.core.ui.common.bucketLengthDays
import app.readylytics.health.core.ui.common.bucketStartForDate
import app.readylytics.health.feature.vitals.cardio.Vo2MaxAssessment
import app.readylytics.health.feature.vitals.cardio.assessVo2Max
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Immutable
data class VitalsChartSeries(
    val hrv: List<DailyDataPoint>,
    val rhr: List<DailyDataPoint>,
    val spo2: List<DailyDataPoint>,
    val bodyTemp: List<DailyDataPoint>,
    val hrvPeriodSummary: PeriodAverageSummary? = null,
    val rhrPeriodSummary: PeriodAverageSummary? = null,
    val spo2PeriodSummary: PeriodAverageSummary? = null,
    val bodyTempPeriodSummary: PeriodAverageSummary? = null,
    val historicalRhrBaseline: List<DailyDataPoint> = emptyList(),
    val historicalHrvBaseline: List<DailyDataPoint> = emptyList(),
    val historicalRhrBaselineAverage: Int? = null,
    val historicalHrvBaselineAverage: Int? = null,
    val historicalRhrZoneBands: List<ZoneBand> = emptyList(),
    val historicalHrvZoneBands: List<ZoneBand> = emptyList(),
    val historicalRhrBucketZoneBands: List<BucketZoneBands> = emptyList(),
    val historicalHrvBucketZoneBands: List<BucketZoneBands> = emptyList(),
)

@Immutable
data class VitalsPresentationState(
    val hrv: PersonalBaselineAssessment,
    val rhr: PersonalBaselineAssessment,
    val spo2: Spo2Assessment,
    val bodyTemp: BodyTemperatureAssessment,
    val bodyTempUnitSystem: UnitSystem,
    val vo2Max: Vo2MaxAssessment,
) {
    companion object {
        fun empty(): VitalsPresentationState =
            buildVitalsPresentationState(
                metrics = null,
                summary = null,
                prefs = UserPreferences(),
                bodyTemperatureBaselineCelsius = null,
            )
    }
}

private fun presentationStateFromAssessments(
    hrv: PersonalBaselineAssessment,
    rhr: PersonalBaselineAssessment,
    spo2: Spo2Assessment,
    bodyTemp: BodyTemperatureAssessment,
    unitSystem: UnitSystem,
    vo2Max: Vo2MaxAssessment,
): VitalsPresentationState =
    VitalsPresentationState(
        hrv = hrv,
        rhr = rhr,
        spo2 = spo2,
        bodyTemp = bodyTemp,
        bodyTempUnitSystem = unitSystem,
        vo2Max = vo2Max,
    )

/**
 * The subset of [VitalsUiState] the four trend charts read. Passing only this into
 * [VitalsTrendSection] means gauge-only or refresh-only state changes never recompose the chart
 * subtree — mirrors [app.readylytics.health.feature.dashboard.DashboardUiState.cardInputs].
 */
@Immutable
data class VitalsChartInputs(
    val chartSeries: VitalsChartSeries,
    val rangeStartMs: Long,
    val selectedRange: TimeRange,
    val presentation: VitalsPresentationState,
    val isLoading: Boolean,
)

fun VitalsUiState.chartInputs(): VitalsChartInputs =
    VitalsChartInputs(
        chartSeries = chartSeries,
        rangeStartMs = rangeStartMs,
        selectedRange = selectedRange,
        presentation = presentation,
        isLoading = isLoading,
    )

internal fun buildVitalsChartSeries(
    summaries: List<DailySummary>,
    startDate: LocalDate,
    range: TimeRange,
    unitSystem: UnitSystem,
    rhrBaselineOverride: Float? = null,
    hrvBaselineOverride: Float? = null,
    rhrOptimalThreshold: Float = 1.1f,
    rhrWarningThreshold: Float = 1.3f,
    hrvOptimalThreshold: Float = 1.1f,
    hrvWarningThreshold: Float = 1.1f,
    endDate: LocalDate = startDate.plusDays(range.days.toLong() - 1),
): VitalsChartSeries {
    fun realPoints(value: (DailySummary) -> Float?): List<DailyDataPoint> =
        summaries
            .filter { it.date in startDate..endDate }
            .mapNotNull { summary ->
                value(summary)?.let {
                    DailyDataPoint(ChronoUnit.DAYS.between(startDate, summary.date).toInt(), it)
                }
            }.sortedBy(DailyDataPoint::dayOffset)

    val (hrvPoints, hrvSummary) =
        realPoints { it.nocturnalHrv?.toFloat() }
            .aggregateByRange(range.granularity, startDate, endDate, range.days)
    val (rhrPoints, rhrSummary) =
        realPoints { it.restingHeartRate?.toFloat() }
            .aggregateByRange(range.granularity, startDate, endDate, range.days)
    val (spo2Points, spo2Summary) =
        realPoints { it.avgSleepingSpo2 }
            .aggregateByRange(range.granularity, startDate, endDate, range.days)
    val (bodyTempPoints, bodyTempSummary) =
        realPoints {
            it.avgSleepingBodyTemp?.let { celsius ->
                UnitConverter.celsiusToDisplayTemperature(celsius, unitSystem)
            }
        }.aggregateByRange(range.granularity, startDate, endDate, range.days, valueDecimalPlaces = 1)

    val rawRhrBaseline: List<DailyDataPoint> =
        realPoints { summary ->
            DailyMetricsMapper.rhrBaselineRounded(summary, rhrBaselineOverride)?.toFloat()
        }
    val rawHrvBaseline: List<DailyDataPoint> =
        realPoints { summary ->
            DailyMetricsMapper.hrvBaselineRounded(summary, hrvBaselineOverride)?.toFloat()
        }

    val window = TrendWindow(startDate, endDate, range.granularity)
    val rhrHistory =
        baselineHistory(rawRhrBaseline, window) {
            rhrZoneBandsForBaseline(it, rhrOptimalThreshold, rhrWarningThreshold)
        }
    val hrvHistory =
        baselineHistory(rawHrvBaseline, window) {
            hrvZoneBandsForBaseline(it, hrvOptimalThreshold, hrvWarningThreshold)
        }

    return VitalsChartSeries(
        hrv = hrvPoints,
        rhr = rhrPoints,
        spo2 = spo2Points,
        bodyTemp = bodyTempPoints,
        hrvPeriodSummary = hrvSummary,
        rhrPeriodSummary = rhrSummary,
        spo2PeriodSummary = spo2Summary,
        bodyTempPeriodSummary = bodyTempSummary,
        historicalRhrBaseline = rhrHistory.perPeriod,
        historicalHrvBaseline = hrvHistory.perPeriod,
        historicalRhrBaselineAverage = rhrHistory.average,
        historicalHrvBaselineAverage = hrvHistory.average,
        historicalRhrZoneBands = rhrHistory.averageBands,
        historicalHrvZoneBands = hrvHistory.averageBands,
        historicalRhrBucketZoneBands = rhrHistory.bandsPerPeriod,
        historicalHrvBucketZoneBands = hrvHistory.bandsPerPeriod,
    )
}

private data class TrendWindow(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val granularity: TrendGranularity,
) {
    fun offsetOf(date: LocalDate): Int = ChronoUnit.DAYS.between(startDate, date).toInt()
}

/** A metric's own baseline over time, with the zones it implies. */
private data class BaselineHistory(
    val perPeriod: List<DailyDataPoint>,
    val average: Int?,
    val averageBands: List<ZoneBand>,
    val bandsPerPeriod: List<BucketZoneBands>,
)

/** Groups the baseline exactly like the values, so each value is compared with its own period's baseline. */
private fun baselineHistory(
    daily: List<DailyDataPoint>,
    window: TrendWindow,
    bandsFor: (Int) -> List<ZoneBand>,
): BaselineHistory {
    val perPeriod = daily.bucketBy(window.granularity, window.startDate, window.endDate)
    val average =
        daily
            .mapNotNull(DailyDataPoint::value)
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.roundToInt()
    return BaselineHistory(
        perPeriod = perPeriod,
        average = average,
        averageBands = average?.let(bandsFor).orEmpty(),
        bandsPerPeriod =
            perPeriod.mapNotNull { period ->
                period.value?.let { window.bucketZoneBands(period.dayOffset, bandsFor(it.roundToInt())) }
            },
    )
}

/** [dayOffset] lies somewhere inside the period, so its first and last day come from the calendar. */
private fun TrendWindow.bucketZoneBands(
    dayOffset: Int,
    bands: List<ZoneBand>,
): BucketZoneBands {
    val periodStart = bucketStartForDate(startDate.plusDays(dayOffset.toLong()), granularity)
    val periodEnd = periodStart.plusDays(bucketLengthDays(periodStart, granularity).toLong())
    return BucketZoneBands(
        startDayOffset = offsetOf(periodStart).coerceAtLeast(0),
        endDayOffset = offsetOf(periodEnd).coerceAtMost(offsetOf(endDate) + 1),
        bands = bands,
    )
}

private val defaultCooperClassifier = CooperNormsClassifier()

internal fun buildVitalsPresentationState(
    metrics: DailyMetrics?,
    summary: DailySummary?,
    prefs: UserPreferences,
    bodyTemperatureBaselineCelsius: Float? = null,
    cooperClassifier: CooperNormsClassifier = defaultCooperClassifier,
): VitalsPresentationState {
    val selectedMetrics = metrics ?: summary?.let { DailyMetricsMapper.toMetrics(it, prefs) }
    val hrvAssessment =
        assessHrv(
            value = selectedMetrics?.nocturnalHrvRounded ?: summary?.nocturnalHrv,
            baseline = selectedMetrics?.hrvBaselineRounded,
            optimalRatio = prefs.hrvOptimalThreshold,
            warningRatio = prefs.hrvWarningThreshold,
        )
    val rhrAssessment =
        assessRhr(
            value = selectedMetrics?.restingHeartRateRounded ?: summary?.restingHeartRate,
            baseline = selectedMetrics?.rhrBaselineRounded,
            optimalRatio = prefs.rhrOptimalThreshold,
            warningRatio = prefs.rhrWarningThreshold,
        )
    val spo2Assessment = assessSpo2(summary?.avgSleepingSpo2)
    val bodyTempAssessment =
        assessBodyTemperature(
            valueCelsius = summary?.avgSleepingBodyTemp,
            baselineCelsius = bodyTemperatureBaselineCelsius,
            thresholdCelsius = prefs.bodyTempElevatedThresholdCelsius,
            unitSystem = prefs.unitSystem,
        )
    val vo2MaxAssessment =
        assessVo2Max(
            vo2Max = summary?.vo2Max,
            source = summary?.vo2MaxSource,
            age = prefs.age,
            gender = prefs.gender,
            classifier = cooperClassifier,
        )

    return presentationStateFromAssessments(
        hrv = hrvAssessment,
        rhr = rhrAssessment,
        spo2 = spo2Assessment,
        bodyTemp = bodyTempAssessment,
        unitSystem = prefs.unitSystem,
        vo2Max = vo2MaxAssessment,
    )
}
