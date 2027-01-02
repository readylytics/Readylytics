package app.readylytics.health.feature.vitals.overview

import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.SPO2_NORMAL_LIMIT_PERCENT
import app.readylytics.health.core.ui.components.ReferenceKind
import app.readylytics.health.core.ui.components.TrendChartData
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.TrendReference
import app.readylytics.health.core.ui.components.TrendZones

/** Oxygen saturation is always drawn on the same scale, so a normal night never looks dramatic. */
private val SPO2_SCALE = 90.0..100.0

// Everything the Vitals trend charts draw, taken from what the state factory has already judged.

internal fun VitalsChartInputs.hrvTrendData(): TrendChartData =
    TrendChartData(
        points = chartSeries.hrv,
        period = trendPeriod(),
        reference =
            TrendReference(
                kind = ReferenceKind.BASELINE,
                value = (presentation.hrv.baseline ?: chartSeries.historicalHrvBaselineAverage)?.toFloat(),
                perPeriod = chartSeries.historicalHrvBaseline,
            ),
        zones =
            TrendZones(
                basis = NormalRangeBasis.PERSONAL_BASELINE,
                bands = presentation.hrv.zoneBands ?: chartSeries.historicalHrvZoneBands,
                perBucket = chartSeries.historicalHrvBucketZoneBands,
            ),
        summary = chartSeries.hrvPeriodSummary,
    )

internal fun VitalsChartInputs.rhrTrendData(): TrendChartData =
    TrendChartData(
        points = chartSeries.rhr,
        period = trendPeriod(),
        reference =
            TrendReference(
                kind = ReferenceKind.BASELINE,
                value = (presentation.rhr.baseline ?: chartSeries.historicalRhrBaselineAverage)?.toFloat(),
                perPeriod = chartSeries.historicalRhrBaseline,
            ),
        zones =
            TrendZones(
                basis = NormalRangeBasis.PERSONAL_BASELINE,
                bands = presentation.rhr.zoneBands ?: chartSeries.historicalRhrZoneBands,
                perBucket = chartSeries.historicalRhrBucketZoneBands,
            ),
        summary = chartSeries.rhrPeriodSummary,
    )

internal fun VitalsChartInputs.spo2TrendData(): TrendChartData =
    TrendChartData(
        points = chartSeries.spo2,
        period = trendPeriod(),
        reference = TrendReference(ReferenceKind.NORMAL_LIMIT, SPO2_NORMAL_LIMIT_PERCENT),
        zones = TrendZones(NormalRangeBasis.REFERENCE, presentation.spo2.zoneBands),
        summary = chartSeries.spo2PeriodSummary,
        alwaysShown = SPO2_SCALE,
    )

internal fun VitalsChartInputs.bodyTempTrendData(calibratingLabel: String): TrendChartData =
    TrendChartData(
        points = chartSeries.bodyTemp,
        period = trendPeriod(),
        reference =
            TrendReference(
                kind = ReferenceKind.BASELINE,
                value = presentation.bodyTemp.baseline,
                unavailableLabel = calibratingLabel,
            ),
        zones = presentation.bodyTemp.zoneBands?.let { TrendZones(NormalRangeBasis.PERSONAL_BASELINE, it) },
        summary = chartSeries.bodyTempPeriodSummary,
    )

private fun VitalsChartInputs.trendPeriod(): TrendPeriod =
    TrendPeriod(rangeStartMs, selectedRange.days, selectedRange.granularity)
