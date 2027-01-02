package app.readylytics.health.feature.workouts

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.preferences.UnitSystem
import app.readylytics.health.core.model.domain.repository.WorkoutData
import app.readylytics.health.core.model.domain.workouts.FatigueCurvePoint
import app.readylytics.health.core.model.domain.workouts.FatigueCurveRange
import app.readylytics.health.core.model.domain.workouts.WorkoutChartConfiguration
import app.readylytics.health.core.model.domain.workouts.WorkoutHistoryConfiguration
import app.readylytics.health.core.scoring.domain.scoring.WorkoutLoadClassification
import app.readylytics.health.core.scoring.domain.workouts.weekly.WeeklyTrainingStats
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricHistory
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

data class WorkoutDisplayItem(
    val workout: WorkoutData,
    val gainedStrain: Float?,
    val computedTrimp: Int?,
    val gainedStrainDisplay: String,
    val classification: WorkoutLoadClassification?,
)

@Immutable
data class WorkoutsUiState(
    val latestSummary: DailySummary? = null,
    val latestMetrics: DailyMetrics? = null,
    val dailyTrimp: List<DailyDataPoint> = emptyList(),
    val dailyStrainRatio: List<DailyDataPoint> = emptyList(),
    val dailyTsb: List<DailyDataPoint> = emptyList(),
    val selectedTrainingLoadMetric: TrainingLoadMetric = TrainingLoadMetric.ACWR,
    val recentWorkouts: List<WorkoutDisplayItem> = emptyList(),
    val selectedRange: TimeRange = TimeRange.SEVEN_DAYS,
    val selectedDate: LocalDate,
    val rangeStartMs: Long,
    val rasDailyBreakdown: List<Pair<String, Float>> = emptyList(),
    val todayRasScore: Float? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val yesterdayStrainRatio: Float? = null,
    val yesterdayReadiness: Float? = null,
    val todayStrainIncrease: Float? = null,
    val todayTsb: Float? = null,
    val weeklyTraining: WeeklyTrainingStats? = null,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val hasDistancePermission: Boolean = true,
    val isRangeChanging: Boolean = false,
    val trimpPeriodSummary: PeriodAverageSummary? = null,
    val strainRatioPeriodSummary: PeriodAverageSummary? = null,
    val residualFatigueCurve: List<FatigueCurvePoint> = emptyList(),
    val selectedFatigueRange: FatigueCurveRange = FatigueCurveRange.ONE_DAY,
    val zoneId: ZoneId = ZoneOffset.UTC,
    val cardHistories: Map<CardId, UniversalMetricHistory> = emptyMap(),
    val cardConfigurations: List<CardConfiguration> = emptyList(),
    val isManagingCards: Boolean = false,
    val chartConfigurations: List<WorkoutChartConfiguration> = emptyList(),
    val isManagingCharts: Boolean = false,
    val historyConfigurations: List<WorkoutHistoryConfiguration> = emptyList(),
    val isManagingHistory: Boolean = false,
) {
    val isManagingWorkoutsLayout: Boolean
        get() = isManagingCards || isManagingCharts || isManagingHistory
}
