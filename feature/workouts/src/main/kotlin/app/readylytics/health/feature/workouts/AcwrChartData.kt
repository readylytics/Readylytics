package app.readylytics.health.feature.workouts

import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.components.TrendPeriod

internal data class AcwrChartData(
    val trimpPoints: List<DailyDataPoint>,
    val ratioPoints: List<DailyDataPoint>,
    val tsbPoints: List<DailyDataPoint>,
    val selectedMetric: TrainingLoadMetric,
    val period: TrendPeriod,
)
