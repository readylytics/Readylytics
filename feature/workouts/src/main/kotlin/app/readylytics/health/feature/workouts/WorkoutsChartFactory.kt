package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.workouts.WorkoutChartConfiguration
import app.readylytics.health.core.model.domain.workouts.WorkoutChartId
import app.readylytics.health.core.ui.components.ChartViewport
import app.readylytics.health.core.ui.components.TrendPeriod

fun buildWorkoutsChartDataMap(
    uiState: WorkoutsUiState,
    period: TrendPeriod,
    viewport: ChartViewport,
    onFatigueRangeSelected: (app.readylytics.health.core.model.domain.workouts.FatigueCurveRange) -> Unit = {},
    onTrainingLoadMetricSelected: (TrainingLoadMetric) -> Unit = {},
): Map<WorkoutChartId, @Composable (WorkoutChartConfiguration) -> Unit> =
    mapOf(
        WorkoutChartId.ACWR_TRIMP to { _: WorkoutChartConfiguration ->
            AcwrChartCard(
                chartData =
                    AcwrChartData(
                        trimpPoints = uiState.dailyTrimp,
                        ratioPoints = uiState.dailyStrainRatio,
                        tsbPoints = uiState.dailyTsb,
                        selectedMetric = uiState.selectedTrainingLoadMetric,
                        period = period,
                    ),
                onMetricSelected = onTrainingLoadMetricSelected,
                viewport = viewport,
                modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.pageHorizontal),
            )
        },
        WorkoutChartId.WEEKLY_TRAINING to { _: WorkoutChartConfiguration ->
            WeeklyTrainingSection(
                stats = uiState.weeklyTraining,
                isLoading = uiState.isLoading,
                modifier = Modifier.fillMaxWidth(),
                parentScrollInProgress = viewport.parentScrollInProgress,
            )
        },
        WorkoutChartId.ACTIVITY_VOLUME to { _: WorkoutChartConfiguration ->
            ActivityVolumeSection(
                stats = uiState.weeklyTraining,
                isLoading = uiState.isLoading,
                unitSystem = uiState.unitSystem,
                hasDistancePermission = uiState.hasDistancePermission,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        WorkoutChartId.TRAINING_MIX to { _: WorkoutChartConfiguration ->
            TrainingMixSection(
                stats = uiState.weeklyTraining,
                isLoading = uiState.isLoading,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        WorkoutChartId.RESIDUAL_FATIGUE_CURVE to { _: WorkoutChartConfiguration ->
            ResidualFatigueSection(
                uiState = uiState,
                onRangeSelected = onFatigueRangeSelected,
                parentScrollInProgress = viewport.parentScrollInProgress,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
