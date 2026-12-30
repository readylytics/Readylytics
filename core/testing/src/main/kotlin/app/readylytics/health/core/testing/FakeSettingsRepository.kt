package app.readylytics.health.core.testing

import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Serves a fixed [UserPreferences] snapshot so scoring can run against real repositories without
 * mocks. Only [updateMaxHeartRate] changes the snapshot; every other write is ignored.
 */
class FakeSettingsRepository(
    initial: UserPreferences,
) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val userPreferences: Flow<UserPreferences> = state

    override suspend fun updateMaxHeartRate(bpm: Int) = state.update { it.copy(maxHeartRate = bpm) }

    override suspend fun bootstrapRasSourceModeIfUnset(hasWorkoutOnlyHistory: Boolean) = Unit

    override suspend fun migrateDeviceSelectionIfNeeded() = Unit

    override suspend fun updateLastSyncTimestamp(timestamp: Long) = Unit

    override suspend fun updateBirthday(date: LocalDate) = Unit

    override suspend fun updateScoringVersion(version: Int) = Unit

    override suspend fun updateInstallDate(dateTimeMs: Long) = Unit

    override suspend fun updateSelectedWorkoutRepairCompleted(completed: Boolean) = Unit

    override suspend fun updateSleepScoreRecalcBaseline(
        weightProfile: SleepScoreWeightProfile,
        goalSleepHours: Float,
        hypersomniaOnsetPercent: Int,
    ) = Unit

    override suspend fun updateTrainingReadinessConfig(config: TrainingReadinessConfig) = Unit
}
