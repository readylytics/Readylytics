package app.readylytics.health.feature.workouts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.cardio.TsbZone
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.normalRange
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator
import app.readylytics.health.core.scoring.domain.cardio.TsbZoneBands
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.components.AttentionMarks
import app.readylytics.health.core.ui.components.ChartViewport
import app.readylytics.health.core.ui.components.TrendChart
import app.readylytics.health.core.ui.components.TrendChartData
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.TrendValueFormat
import app.readylytics.health.core.ui.components.TrendZones

private val TsbZones = TrendZones(NormalRangeBasis.REFERENCE, TsbZoneBands)

/** Training stress balance: fitness minus fatigue. Positive values are fresh, negative ones tired. */
@Composable
internal fun TsbChart(
    points: List<DailyDataPoint>,
    period: TrendPeriod,
    viewport: ChartViewport,
    modifier: Modifier = Modifier,
) {
    val unit = stringResource(R.string.training_load_metric_tsb_toggle)
    TrendChart(
        data = remember(points, period) { tsbTrendData(points, period) },
        format = remember(unit) { TrendValueFormat(unit, isSigned = true, levelNameRes = ::tsbLevelNameRes) },
        viewport = viewport,
        modifier = modifier.testTag("TsbChart"),
        attentionMarks = AttentionMarks.FOCUSED_DAY,
    )
}

private fun tsbTrendData(
    points: List<DailyDataPoint>,
    period: TrendPeriod,
): TrendChartData {
    val optimal = requireNotNull(TsbZoneBands.normalRange(NormalRangeBasis.REFERENCE))
    return TrendChartData(
        points = points,
        period = period,
        zones = TsbZones,
        alwaysShown = optimal.lowerBound..optimal.upperBound,
    )
}

internal fun tsbLevelNameRes(tsb: Float): Int =
    when (TrainingStressBalanceCalculator.zoneOf(tsb)) {
        TsbZone.VERY_FRESH_OR_TRANSITION -> R.string.tsb_zone_very_fresh
        TsbZone.FRESH_PEAKED -> R.string.tsb_zone_fresh
        TsbZone.OPTIMAL_PRODUCTIVE -> R.string.tsb_zone_optimal
        TsbZone.FATIGUED_OVERLOAD -> R.string.tsb_zone_fatigued
        TsbZone.HIGH_RISK_OVERREACHED -> R.string.tsb_zone_overreached
    }
