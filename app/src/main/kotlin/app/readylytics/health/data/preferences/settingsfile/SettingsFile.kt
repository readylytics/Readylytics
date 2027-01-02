package app.readylytics.health.data.preferences.settingsfile

import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.data.preferences.Gender
import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.model.data.preferences.SyncPreference
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.preferences.Vo2MaxEstimationMethod
import app.readylytics.health.core.model.domain.preferences.Vo2MaxSourceMode
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.scoring.TrimpModel
import app.readylytics.health.core.model.domain.sleep.SleepChartConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepTopCardConfiguration
import app.readylytics.health.core.model.domain.vitals.VitalsChartConfiguration
import app.readylytics.health.core.model.domain.workouts.WorkoutChartConfiguration
import app.readylytics.health.core.model.domain.workouts.WorkoutHistoryConfiguration
import app.readylytics.health.core.model.domain.workouts.detail.WorkoutDetailItemConfiguration
import kotlinx.serialization.Serializable
import java.time.DayOfWeek

internal const val SETTINGS_FILE_FORMAT = "readylytics-settings"
internal const val SETTINGS_FILE_VERSION = 1

/**
 * The exported settings. Plain JSON that the user may edit, so nothing in it is trusted: a missing,
 * unknown or out-of-range value keeps the current setting. For [SettingsFileProfile] and the overrides,
 * a missing value means "not set", because that is what an export of an unset value looks like.
 *
 * Progress markers (last sync, scoring version, what the last recalculation used) describe the data on
 * one device and are left out, and so is the scoring time zone, which belongs to the stored days.
 */
@Serializable
internal data class SettingsFile(
    val format: String,
    val version: Int,
    val profile: SettingsFileProfile = SettingsFileProfile(),
    val heartRate: SettingsFileHeartRate = SettingsFileHeartRate(),
    val sleep: SettingsFileSleep = SettingsFileSleep(),
    val scoring: SettingsFileScoring = SettingsFileScoring(),
    val display: SettingsFileDisplay = SettingsFileDisplay(),
    val data: SettingsFileData = SettingsFileData(),
    val layouts: SettingsFileLayouts = SettingsFileLayouts(),
)

@Serializable
internal data class SettingsFileProfile(
    val birthDate: String? = null,
    val gender: Gender? = null,
    val heightCm: Float? = null,
    val physiologyProfile: PhysiologyProfile? = null,
)

@Serializable
internal data class SettingsFileHeartRate(
    val maxHeartRate: Int? = null,
    val autoCalculateMaxHr: Boolean? = null,
    val manualZoneEditing: Boolean? = null,
    /** Lower limit of zone 1, then the upper limits of zones 1 to 4. */
    val zoneLimitsPercent: List<Float>? = null,
    val zoneLimitsBpm: List<Int>? = null,
    val restingHrPercentile: Int? = null,
    val restingHrMinutesBeforeWaking: Int? = null,
    val restingHrMinutesAfterWaking: Int? = null,
    val hrrToleranceSeconds: Int? = null,
    val hrvBaselineOverride: Float? = null,
    val rhrBaselineOverride: Float? = null,
    val hrvOptimalThreshold: Float? = null,
    val hrvWarningThreshold: Float? = null,
    val rhrOptimalThreshold: Float? = null,
    val rhrWarningThreshold: Float? = null,
    val bodyTempElevatedThresholdCelsius: Float? = null,
)

@Serializable
internal data class SettingsFileSleep(
    val goalSleepHours: Float? = null,
    val scoreWeightProfile: SleepScoreWeightProfile? = null,
    val hypersomniaOnsetPercent: Int? = null,
    val consistencyThresholdMinutes: Int? = null,
    val consistencyEvaluationDays: Int? = null,
    val consistencyBaselineDays: Int? = null,
    val circadianThresholdMinutes: Int? = null,
    val coreMergeGapMinutes: Int? = null,
    val supplementalCutoffMinutesOfDay: Int? = null,
    val minimumCountedSegmentMinutes: Int? = null,
    val supplementalArchitectureCoveragePercent: Int? = null,
)

@Serializable
internal data class SettingsFileScoring(
    val trimpModel: TrimpModel? = null,
    val banisterMultiplier: Float? = null,
    val chengBeta: Float? = null,
    val itrimB: Float? = null,
    val rasScalingFactor: Float? = null,
    val strainLoadSourceMode: LoadSourceMode? = null,
    val rasSourceMode: LoadSourceMode? = null,
    val residualFatigueHalfLifeHours: Float? = null,
    val residualFatigueGain: Float? = null,
    val trainingReadinessResidualFatigueScale: Float? = null,
    val trainingReadinessLoadBalanceWeight: Float? = null,
    val vo2MaxSourceMode: Vo2MaxSourceMode? = null,
    val vo2MaxEstimationMethod: Vo2MaxEstimationMethod? = null,
    val stepGoal: Int? = null,
)

@Serializable
internal data class SettingsFileDisplay(
    val appTheme: AppTheme? = null,
    val dynamicColorEnabled: Boolean? = null,
    val fallbackThemeColor: FallbackThemeColor? = null,
    val isCustomPaletteEnabled: Boolean? = null,
    val customPrimaryColor: Long? = null,
    val customSecondaryColor: Long? = null,
    val customTertiaryColor: Long? = null,
    val unitSystem: UnitSystem? = null,
    val weekStartDay: DayOfWeek? = null,
    val lastGlobalDisplayMode: DashboardCardDisplayMode? = null,
)

@Serializable
internal data class SettingsFileData(
    val syncPreference: SyncPreference? = null,
    val syncIntervalHours: Int? = null,
    val backgroundSyncEnabled: Boolean? = null,
    val backgroundSyncIntervalMinutes: Int? = null,
    val retentionDaysEnabled: Boolean? = null,
    val retentionDays: Int? = null,
    val primaryDeviceName: String? = null,
    val deviceByDataType: Map<String, String> = emptyMap(),
)

@Serializable
internal data class SettingsFileLayouts(
    val dashboardCards: LenientList<CardConfiguration>? = null,
    val vitalsCards: LenientList<CardConfiguration>? = null,
    val vitalsCharts: LenientList<VitalsChartConfiguration>? = null,
    val sleepTopCards: LenientList<SleepTopCardConfiguration>? = null,
    val sleepCharts: LenientList<SleepChartConfiguration>? = null,
    val sleepMetricCards: LenientList<SleepMetricCardConfiguration>? = null,
    val workoutCards: LenientList<CardConfiguration>? = null,
    val workoutCharts: LenientList<WorkoutChartConfiguration>? = null,
    val workoutHistory: LenientList<WorkoutHistoryConfiguration>? = null,
    val workoutDetails: Map<String, LenientList<WorkoutDetailItemConfiguration>>? = null,
)
