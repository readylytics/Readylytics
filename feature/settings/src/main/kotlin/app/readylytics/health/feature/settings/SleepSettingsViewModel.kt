package app.readylytics.health.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.di.ApplicationScope
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.preferences.SleepSettings
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.scoring.RecomputeToday
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.model.domain.validation.SettingsValidators
import app.readylytics.health.core.model.domain.validation.ValidationResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class SleepSettingsViewModel
    @Inject
    constructor(
        private val settingsReader: UserPreferencesReader,
        private val sleepSettings: SleepSettings,
        private val recomputeToday: RecomputeToday,
        private val historicalResyncController: HistoricalResyncController,
        @param:ApplicationScope private val appScope: CoroutineScope,
        private val clock: Clock,
    ) : ViewModel() {
        val uiState: StateFlow<SleepSettingsState> =
            settingsReader.userPreferences
                .map { prefs ->
                    SleepSettingsState(
                        goalSleepHours = prefs.goalSleepHours,
                        hrvBaselineOverride = prefs.hrvBaselineOverride,
                        rhrBaselineOverride = prefs.rhrBaselineOverride,
                        restingHrPercentile = prefs.restingHrPercentile,
                        restingHrWindow = prefs.restingHrWindow,
                        strainLoadSourceMode = prefs.strainLoadSourceMode,
                        rasSourceMode = prefs.rasSourceMode,
                        coreMergeGapMinutes = prefs.coreMergeGapMinutes,
                        supplementalCutoffMinutesOfDay = prefs.supplementalCutoffMinutesOfDay,
                        minimumCountedSleepSegmentMinutes = prefs.minimumCountedSleepSegmentMinutes,
                        supplementalArchitectureCoveragePercent = prefs.supplementalArchitectureCoveragePercent,
                        sleepScoreWeightProfile = prefs.sleepScoreWeightProfile,
                        hypersomniaOnsetPercent = prefs.hypersomniaOnsetPercent,
                        hasPendingSleepScoreRecalc =
                            prefs.sleepScoreWeightProfile !=
                                (prefs.lastRecalcSleepScoreWeightProfile ?: SleepScoreWeightProfile.DEFAULT) ||
                                prefs.goalSleepHours !=
                                (prefs.lastRecalcGoalSleepHours ?: SettingsDefaults.GOAL_SLEEP_HOURS) ||
                                prefs.hypersomniaOnsetPercent !=
                                (prefs.lastRecalcHypersomniaOnsetPercent ?: SettingsDefaults.HYPERSOMNIA_ONSET_PERCENT),
                    )
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5000),
                    initialValue = SleepSettingsState(),
                )

        private suspend fun recomputeToday() {
            recomputeToday.execute(LocalDate.now(clock))
        }

        private fun saveAndRecomputeToday(save: suspend () -> Unit) {
            appScope.launch {
                save()
                recomputeToday()
            }
        }

        private fun saveIfValid(
            validation: ValidationResult,
            save: suspend () -> Unit,
        ) {
            if (validation is ValidationResult.Valid) saveAndRecomputeToday(save)
        }

        fun onEvent(event: SettingsEvent) {
            when (event) {
                is SettingsEvent.GoalSleepHoursChanged ->
                    saveAndRecomputeToday { sleepSettings.updateGoalSleepHours(hours = event.hours) }

                is SettingsEvent.SleepScoreWeightProfileChanged ->
                    saveAndRecomputeToday { sleepSettings.updateSleepScoreWeightProfile(event.profile) }

                is SettingsEvent.HypersomniaOnsetPercentChanged ->
                    saveIfValid(SettingsValidators.HYPERSOMNIA_ONSET_PERCENT_RULE.validate(event.percent)) {
                        sleepSettings.updateHypersomniaOnsetPercent(event.percent)
                    }

                SettingsEvent.RecalculateScores ->
                    appScope.launch { historicalResyncController.requestScoreRecompute() }

                is SettingsEvent.StrainLoadSourceModeChanged ->
                    appScope.launch { sleepSettings.updateStrainLoadSourceMode(event.mode) }

                is SettingsEvent.RasSourceModeChanged ->
                    appScope.launch { sleepSettings.updateRasSourceMode(event.mode) }

                else -> {
                    onSleepDayPolicyEvent(event)
                    onHeartBaselineEvent(event)
                }
            }
        }

        private fun onSleepDayPolicyEvent(event: SettingsEvent) {
            when (event) {
                is SettingsEvent.CoreMergeGapMinutesChanged ->
                    saveIfValid(SettingsValidators.CORE_MERGE_GAP_MINUTES_RULE.validate(event.minutes)) {
                        sleepSettings.updateCoreMergeGapMinutes(event.minutes)
                    }

                is SettingsEvent.SupplementalCutoffMinutesOfDayChanged ->
                    saveIfValid(SettingsValidators.SUPPLEMENTAL_CUTOFF_MINUTES_OF_DAY_RULE.validate(event.minutes)) {
                        sleepSettings.updateSupplementalCutoffMinutesOfDay(event.minutes)
                    }

                is SettingsEvent.MinimumCountedSleepSegmentMinutesChanged ->
                    saveIfValid(
                        SettingsValidators.MINIMUM_COUNTED_SLEEP_SEGMENT_MINUTES_RULE.validate(event.minutes),
                    ) {
                        sleepSettings.updateMinimumCountedSleepSegmentMinutes(event.minutes)
                    }

                is SettingsEvent.SupplementalArchitectureCoveragePercentChanged ->
                    saveIfValid(
                        SettingsValidators.SUPPLEMENTAL_ARCHITECTURE_COVERAGE_PERCENT_RULE.validate(event.percent),
                    ) {
                        sleepSettings.updateSupplementalArchitectureCoveragePercent(event.percent)
                    }

                else -> {}
            }
        }

        private fun onHeartBaselineEvent(event: SettingsEvent) {
            when (event) {
                is SettingsEvent.HrvBaselineChanged ->
                    saveIfValid(SettingsValidators.HRV_BASELINE_RULE.validate(event.text)) {
                        sleepSettings.updateHrvBaselineOverride(rmssdMs = event.text.toIntOrNull()?.toFloat())
                    }

                SettingsEvent.HrvBaselineCleared ->
                    saveAndRecomputeToday { sleepSettings.updateHrvBaselineOverride(rmssdMs = null) }

                is SettingsEvent.RhrBaselineChanged ->
                    saveIfValid(SettingsValidators.RHR_BASELINE_RULE.validate(event.text)) {
                        sleepSettings.updateRhrBaselineOverride(bpm = event.text.toIntOrNull()?.toFloat())
                    }

                SettingsEvent.RhrBaselineCleared ->
                    saveAndRecomputeToday { sleepSettings.updateRhrBaselineOverride(bpm = null) }

                is SettingsEvent.RestingHrPercentileChanged ->
                    saveIfValid(
                        SettingsValidators.RESTING_HR_PERCENTILE_RULE.validate(event.percentile.toString()),
                    ) {
                        sleepSettings.updateRestingHrPercentile(percentile = event.percentile)
                    }

                is SettingsEvent.RestingHrWindowChanged -> applyRestingHrWindow(event.window)

                else -> {}
            }
        }

        /** Recomputes the whole history: today alone would be compared with a baseline from the old window. */
        private fun applyRestingHrWindow(window: RestingHrWindow) {
            val validation = SettingsValidators.RESTING_HR_WINDOW_RULE.validate(window)
            if (validation !is ValidationResult.Valid) return
            appScope.launch {
                sleepSettings.updateRestingHrWindow(window)
                historicalResyncController.requestScoreRecompute()
            }
        }
    }
