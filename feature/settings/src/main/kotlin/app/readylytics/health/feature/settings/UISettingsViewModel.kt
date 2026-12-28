package app.readylytics.health.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.domain.preferences.DisplaySettings
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.preferences.appliedTrainingReadinessConfig
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.scoring.TrimpModel
import app.readylytics.health.core.model.domain.sync.HealthDataRefresh
import app.readylytics.health.core.model.domain.validation.SettingsValidators
import app.readylytics.health.core.model.domain.validation.ValidationResult
import app.readylytics.health.core.model.domain.workouts.WorkoutDetailLayoutRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UISettingsViewModel
    @Inject
    constructor(
        private val settingsRepo: UserPreferencesReader,
        private val displaySettings: DisplaySettings,
        private val healthDataRefresh: HealthDataRefresh,
        private val workoutDetailLayoutRepository: WorkoutDetailLayoutRepository,
    ) : ViewModel() {
        // Internal property to allow overriding in tests
        var sharingStarted: SharingStarted = SharingStarted.WhileSubscribed(5000)

        val uiState: StateFlow<UIState> by lazy {
            settingsRepo.userPreferences
                .map { prefs ->
                    val appliedTrainingReadiness = prefs.appliedTrainingReadinessConfig()
                    val scaleChanged =
                        prefs.trainingReadinessResidualFatigueScale != appliedTrainingReadiness.residualFatigueScale
                    val weightChanged =
                        prefs.trainingReadinessLoadBalanceWeight != appliedTrainingReadiness.loadBalanceWeight
                    UIState(
                        appTheme = prefs.appTheme,
                        dynamicColorEnabled = prefs.dynamicColorEnabled,
                        fallbackThemeColor = prefs.fallbackThemeColor,
                        hrrToleranceSeconds = prefs.hrrToleranceSeconds,
                        rasScalingFactor = prefs.rasScalingFactor,
                        stepGoal = prefs.stepGoal,
                        retentionDaysEnabled = prefs.retentionDaysEnabled,
                        retentionDays = prefs.retentionDays,
                        trimpModel = prefs.trimpModel,
                        banisterMultiplier = prefs.banisterMultiplier,
                        chengBeta = prefs.chengBeta,
                        itrimB = prefs.itrimB,
                        residualFatigueHalfLifeHours = prefs.residualFatigueHalfLifeHours,
                        residualFatigueGain = prefs.residualFatigueGain,
                        unitSystem = prefs.unitSystem,
                        weekStartDay = prefs.weekStartDay,
                        isCustomPaletteEnabled = prefs.isCustomPaletteEnabled,
                        customSecondaryColor = prefs.customSecondaryColor,
                        customTertiaryColor = prefs.customTertiaryColor,
                        customPrimaryColor = prefs.customPrimaryColor,
                        trainingReadinessResidualFatigueScale = prefs.trainingReadinessResidualFatigueScale,
                        trainingReadinessLoadBalanceWeight = prefs.trainingReadinessLoadBalanceWeight,
                        appliedTrainingReadinessResidualFatigueScale = appliedTrainingReadiness.residualFatigueScale,
                        appliedTrainingReadinessLoadBalanceWeight = appliedTrainingReadiness.loadBalanceWeight,
                        hasPendingTrainingReadinessRecalc = scaleChanged || weightChanged,
                    )
                }.stateIn(
                    scope = viewModelScope,
                    started = sharingStarted,
                    initialValue = UIState(),
                )
        }

        fun onEvent(event: SettingsEvent) {
            when (event) {
                is SettingsEvent.AppThemeChanged ->
                    viewModelScope.launch { displaySettings.updateAppTheme(theme = event.theme) }
                is SettingsEvent.DynamicColorEnabledChanged ->
                    viewModelScope.launch { displaySettings.updateDynamicColorEnabled(enabled = event.enabled) }
                is SettingsEvent.FallbackThemeColorChanged ->
                    viewModelScope.launch {
                        displaySettings.updateFallbackThemeColor(color = event.color)
                        displaySettings.updateCustomPrimaryColor(color = event.color.seedColor)
                    }
                is SettingsEvent.RasScalingFactorChanged -> {
                    val validation = SettingsValidators.RAS_SCALING_FACTOR_RULE.validate(event.value)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateRasScalingFactor(value = event.value)
                            healthDataRefresh.refreshHistorical()
                        }
                    }
                }
                is SettingsEvent.StepGoalChanged -> {
                    val validation = SettingsValidators.STEP_GOAL_RULE.validate(event.steps.toString())
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateStepGoal(steps = event.steps)
                            healthDataRefresh.refreshAffectedWindow()
                        }
                    }
                }
                is SettingsEvent.HrrToleranceSecondsChanged -> {
                    val validation = SettingsValidators.HRR_TOLERANCE_RULE.validate(event.value.toString())
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateHrrToleranceSeconds(event.value)
                        }
                    }
                }
                is SettingsEvent.RetentionDaysEnabledChanged ->
                    viewModelScope.launch { displaySettings.updateRetentionDaysEnabled(enabled = event.enabled) }
                is SettingsEvent.RetentionDaysChanged -> {
                    val validation = SettingsValidators.RETENTION_DAYS_RULE.validate(event.days.toString())
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch { displaySettings.updateRetentionDays(days = event.days) }
                    }
                }
                is SettingsEvent.TrimpModelChanged ->
                    viewModelScope.launch {
                        displaySettings.updateTrimpModel(event.model)
                        // SCORE-007: the TRIMP model is the textbook historical-scope setting --
                        // every persisted day's TRIMP/RAS/ATL/CTL was computed under the old model.
                        healthDataRefresh.refreshHistorical()
                    }
                is SettingsEvent.BanisterMultiplierChanged -> {
                    val validation = SettingsValidators.TRIMP_BANISTER_MULTIPLIER_RULE.validate(event.value)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateBanisterMultiplier(event.value)
                            healthDataRefresh.refreshHistorical()
                        }
                    }
                }
                is SettingsEvent.ChengBetaChanged -> {
                    val validation = SettingsValidators.TRIMP_CHENG_BETA_RULE.validate(event.value)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateChengBeta(event.value)
                            healthDataRefresh.refreshHistorical()
                        }
                    }
                }
                is SettingsEvent.ItrimBChanged -> {
                    val validation = SettingsValidators.TRIMP_ITRIMP_B_FACTOR_RULE.validate(event.value)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateItrimB(event.value)
                            healthDataRefresh.refreshHistorical()
                        }
                    }
                }
                is SettingsEvent.ResidualFatigueHalfLifeChanged -> {
                    val validation = SettingsValidators.FATIGUE_HALF_LIFE_RULE.validate(event.hours)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateResidualFatigueHalfLifeHours(event.hours)
                            healthDataRefresh.refreshHistorical()
                        }
                    }
                }
                is SettingsEvent.ResidualFatigueGainChanged -> {
                    val validation = SettingsValidators.FATIGUE_GAIN_RULE.validate(event.value)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateResidualFatigueGain(event.value)
                            healthDataRefresh.refreshHistorical()
                        }
                    }
                }
                SettingsEvent.ResetFatigueToDefaults ->
                    viewModelScope.launch {
                        displaySettings.resetResidualFatigueToDefaults()
                        healthDataRefresh.refreshHistorical()
                    }
                is SettingsEvent.TrainingReadinessScaleChanged -> {
                    val validation =
                        SettingsValidators.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE_RULE.validate(event.scale)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateTrainingReadinessParameters(
                                scale = event.scale,
                                weight = uiState.value.trainingReadinessLoadBalanceWeight,
                            )
                        }
                    }
                }
                is SettingsEvent.TrainingReadinessLoadBalanceWeightChanged -> {
                    val validation =
                        SettingsValidators.TRAINING_READINESS_LOAD_BALANCE_WEIGHT_RULE.validate(event.weight)
                    if (validation is ValidationResult.Valid) {
                        viewModelScope.launch {
                            displaySettings.updateTrainingReadinessParameters(
                                scale = uiState.value.trainingReadinessResidualFatigueScale,
                                weight = event.weight,
                            )
                        }
                    }
                }
                SettingsEvent.ResetTrainingReadinessToDefaults ->
                    viewModelScope.launch { displaySettings.resetTrainingReadinessToDefaults() }
                SettingsEvent.RecalculateTrainingReadiness ->
                    viewModelScope.launch {
                        healthDataRefresh.refreshTrainingReadiness(
                            TrainingReadinessConfig(
                                residualFatigueScale = uiState.value.trainingReadinessResidualFatigueScale,
                                loadBalanceWeight = uiState.value.trainingReadinessLoadBalanceWeight,
                            ),
                        )
                    }
                SettingsEvent.WorkoutDetailLayoutsResetConfirmed ->
                    viewModelScope.launch { workoutDetailLayoutRepository.resetAll() }
                SettingsEvent.ResetTrimpToProfileDefaults ->
                    viewModelScope.launch {
                        val profile = settingsRepo.userPreferences.first().physiologyProfile
                        displaySettings.updateTrimpModel(TrimpModel.BANISTER)
                        displaySettings.updateBanisterMultiplier(profile.banisterMultiplier)
                        displaySettings.updateChengBeta(profile.defaultChengBeta)
                        displaySettings.updateItrimB(profile.defaultItrimB)
                        healthDataRefresh.refreshHistorical()
                    }
                is SettingsEvent.UnitSystemChanged ->
                    viewModelScope.launch { displaySettings.updateUnitSystem(unitSystem = event.unitSystem) }
                is SettingsEvent.WeekStartDayChanged ->
                    viewModelScope.launch { displaySettings.updateWeekStartDay(day = event.weekStartDay) }
                is SettingsEvent.CustomPaletteEnabledChanged ->
                    viewModelScope.launch { displaySettings.updateCustomPaletteEnabled(enabled = event.enabled) }
                is SettingsEvent.CustomSecondaryColorChanged ->
                    viewModelScope.launch { displaySettings.updateCustomSecondaryColor(color = event.color) }
                is SettingsEvent.CustomTertiaryColorChanged ->
                    viewModelScope.launch { displaySettings.updateCustomTertiaryColor(color = event.color) }
                is SettingsEvent.CustomPrimaryColorChanged ->
                    viewModelScope.launch {
                        displaySettings.updateCustomPrimaryColor(color = event.color)
                        FallbackThemeColor.entries.find { it.seedColor == event.color }?.let {
                            displaySettings.updateFallbackThemeColor(it)
                        }
                    }
                else -> {}
            }
        }
    }
