package app.readylytics.health.core.model.domain.preferences

import app.readylytics.health.core.model.domain.preferences.Vo2MaxSourceMode

import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.BackupSchedule
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.data.preferences.SyncPreference
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.scoring.TrimpModel
import java.time.DayOfWeek
import java.time.LocalDate

interface AboutPreferences {
    suspend fun updateAboutDismissed(dismissed: Boolean)
}

interface PhysiologySettings {
    suspend fun updateBirthday(date: LocalDate)
    suspend fun updateAge(age: Int)
    suspend fun updateGender(gender: String?)
    suspend fun updateHeight(heightCm: Float?)
    suspend fun updatePhysiologyProfile(profile: PhysiologyProfile)
    suspend fun updateVo2MaxSourceMode(mode: Vo2MaxSourceMode)
    suspend fun updateVo2MaxEstimationMethod(method: Vo2MaxEstimationMethod)
}

interface HeartRateZoneSettings {
    suspend fun updateMaxHeartRate(bpm: Int)
    suspend fun updateAutoCalculateMaxHr(enabled: Boolean)
    suspend fun updateManualZoneEditing(enabled: Boolean)
    suspend fun updateZonePercentages(
        z1Min: Float,
        z1Max: Float,
        z2Max: Float,
        z3Max: Float,
        z4Max: Float,
    )

    suspend fun updateZoneBpms(
        z1Min: Int,
        z1Max: Int,
        z2Max: Int,
        z3Max: Int,
        z4Max: Int,
    )
}

interface SleepSettings {
    suspend fun updateGoalSleepHours(hours: Float)
    suspend fun updateHrvBaselineOverride(rmssdMs: Float?)
    suspend fun updateRhrBaselineOverride(bpm: Float?)
    suspend fun updateRestingHrPercentile(percentile: Int)
    suspend fun updateRestingHrWindow(window: RestingHrWindow)
    suspend fun updateStrainLoadSourceMode(mode: LoadSourceMode)
    suspend fun updateRasSourceMode(mode: LoadSourceMode)
    suspend fun updateCoreMergeGapMinutes(minutes: Int)
    suspend fun updateSupplementalCutoffMinutesOfDay(minutes: Int)
    suspend fun updateMinimumCountedSleepSegmentMinutes(minutes: Int)
    suspend fun updateSupplementalArchitectureCoveragePercent(percent: Int)
    suspend fun updateSleepScoreWeightProfile(profile: SleepScoreWeightProfile)
    suspend fun updateHypersomniaOnsetPercent(percent: Int)
}

interface ThresholdSettings {
    suspend fun updateHrvOptimalThreshold(value: Float)
    suspend fun updateHrvWarningThreshold(value: Float)
    suspend fun updateRhrOptimalThreshold(value: Float)
    suspend fun updateRhrWarningThreshold(value: Float)
    suspend fun updateBodyTempElevatedThreshold(value: Float)
    suspend fun updateConsistencyThresholdMinutes(minutes: Int)
    suspend fun updateConsistencyEvaluationDays(days: Int)
    suspend fun updateConsistencyBaselineDays(days: Int)
}

interface ThemeSettings {
    suspend fun updateAppTheme(theme: AppTheme)
    suspend fun updateDynamicColorEnabled(enabled: Boolean)
    suspend fun updateFallbackThemeColor(color: FallbackThemeColor)
    suspend fun updateCustomPaletteEnabled(enabled: Boolean)
    suspend fun updateCustomPrimaryColor(color: Long)
    suspend fun updateCustomSecondaryColor(color: Long)
    suspend fun updateCustomTertiaryColor(color: Long)
}

interface DisplayGoalSettings {
    suspend fun updateUnitSystem(unitSystem: UnitSystem)
    suspend fun updateWeekStartDay(day: DayOfWeek)
    suspend fun updateHrrToleranceSeconds(value: Int)
    suspend fun updateRasScalingFactor(value: Float)
    suspend fun updateStepGoal(steps: Int)
    suspend fun updateRetentionDaysEnabled(enabled: Boolean)
    suspend fun updateRetentionDays(days: Int)
}

interface TrimpSettings {
    suspend fun updateTrimpModel(model: TrimpModel)
    suspend fun updateBanisterMultiplier(value: Float)
    suspend fun updateChengBeta(value: Float)
    suspend fun updateItrimB(value: Float)
}

interface FatigueSettings {
    suspend fun updateResidualFatigueHalfLifeHours(hours: Float)
    suspend fun updateResidualFatigueGain(value: Float)
    suspend fun resetResidualFatigueToDefaults()
    suspend fun updateTrainingReadinessParameters(scale: Float, weight: Float)
    suspend fun resetTrainingReadinessToDefaults()
    suspend fun updateAppliedTrainingReadinessParameters(config: TrainingReadinessConfig)
    suspend fun updateBulkDisplayModeNoticeDismissed(dismissed: Boolean)
    suspend fun updateLastGlobalDisplayMode(mode: DashboardCardDisplayMode?)
}

interface DisplaySettings :
    ThemeSettings,
    DisplayGoalSettings,
    TrimpSettings,
    FatigueSettings

interface SyncSettings {
    suspend fun updateSyncPreference(pref: SyncPreference)
    suspend fun updateSyncIntervalHours(hours: Int)
    suspend fun updateBackgroundSyncEnabled(enabled: Boolean)
    suspend fun updateBackgroundSyncIntervalMinutes(minutes: Int)
}

interface DeviceSettings {
    suspend fun getAvailableDevices(): List<String>
    suspend fun clearDeviceCache()
    suspend fun migrateDeviceSelectionIfNeeded()
    suspend fun updatePrimaryDevice(deviceName: String?)
    suspend fun updateDeviceForDataType(dataTypeKey: String, deviceLabel: String?)
    suspend fun applyDeviceOverrides(overrides: Map<String, String?>)
    suspend fun updateDeviceChangeNoticeDismissed(dismissed: Boolean)
}

interface BackupSettings {
    suspend fun updateBackupDirectoryUri(uri: String?)
    suspend fun updateBackupPasswordHash(hash: String?)
    suspend fun updateBackupSchedule(schedule: BackupSchedule)
    suspend fun updateLastBackupTimestamp(timestamp: Long)
}
