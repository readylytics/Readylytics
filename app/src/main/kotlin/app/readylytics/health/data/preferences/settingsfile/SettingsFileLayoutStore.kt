package app.readylytics.health.data.preferences.settingsfile

import app.readylytics.health.core.model.domain.dashboard.CardConfigurationRepository
import app.readylytics.health.core.model.domain.sleep.SleepLayoutRepository
import app.readylytics.health.core.model.domain.vitals.VitalsLayoutRepository
import app.readylytics.health.core.model.domain.workouts.WorkoutDetailLayoutRepository
import app.readylytics.health.core.model.domain.workouts.WorkoutsLayoutRepository
import app.readylytics.health.data.preferences.WorkoutDetailLayoutMapper
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Reads and writes the card and chart layouts of all screens as one unit. */
internal class SettingsFileLayoutStore
    @Inject
    constructor(
        private val dashboard: CardConfigurationRepository,
        private val vitals: VitalsLayoutRepository,
        private val sleep: SleepLayoutRepository,
        private val workouts: WorkoutsLayoutRepository,
        private val workoutDetails: WorkoutDetailLayoutRepository,
    ) {
        suspend fun read() =
            SettingsFileLayouts(
                dashboardCards = dashboard.dashboardCardConfigurations().first(),
                vitalsCards = vitals.vitalsCardConfigurations().first(),
                vitalsCharts = vitals.vitalsChartConfigurations().first(),
                sleepTopCards = sleep.sleepTopCardConfigurations().first(),
                sleepCharts = sleep.sleepChartConfigurations().first(),
                sleepMetricCards = sleep.sleepMetricCardConfigurations().first(),
                workoutCards = workouts.workoutCardConfigurations().first(),
                workoutCharts = workouts.workoutChartConfigurations().first(),
                workoutHistory = workouts.workoutHistoryConfigurations().first(),
                workoutDetails = workoutDetails.allLayouts().first().mapKeys { it.key.name },
            )

        suspend fun write(layouts: SettingsFileLayouts) {
            layouts.dashboardCards?.let { dashboard.updateDashboardCardConfigurations(it) }
            layouts.vitalsCards?.let { vitals.updateVitalsCardConfigurations(it) }
            layouts.vitalsCharts?.let { vitals.updateVitalsChartConfigurations(it) }
            layouts.sleepTopCards?.let { sleep.updateSleepTopCardConfigurations(it) }
            layouts.sleepCharts?.let { sleep.updateSleepChartConfigurations(it) }
            layouts.sleepMetricCards?.let { sleep.updateSleepMetricCardConfigurations(it) }
            layouts.workoutCards?.let { workouts.updateWorkoutCardConfigurations(it) }
            layouts.workoutCharts?.let { workouts.updateWorkoutChartConfigurations(it) }
            layouts.workoutHistory?.let { workouts.updateWorkoutHistoryConfigurations(it) }
            layouts.workoutDetails?.let { details ->
                workoutDetails.replaceAll(
                    details
                        .mapNotNull { (key, items) -> WorkoutDetailLayoutMapper.typeFromKey(key)?.let { it to items } }
                        .toMap(),
                )
            }
        }
    }
