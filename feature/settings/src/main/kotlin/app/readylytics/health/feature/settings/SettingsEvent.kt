package app.readylytics.health.feature.settings

import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.BackupSchedule
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.data.preferences.Gender
import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.model.data.preferences.SyncPreference
import app.readylytics.health.core.model.domain.backup.BackupFileInfo
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.preferences.Vo2MaxEstimationMethod
import app.readylytics.health.core.model.domain.preferences.Vo2MaxSourceMode
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.scoring.TrimpModel
import java.time.LocalDate

sealed interface SettingsEvent {
    data class GoalSleepHoursChanged(
        val hours: Float,
    ) : SettingsEvent

    data class SleepScoreWeightProfileChanged(
        val profile: SleepScoreWeightProfile,
    ) : SettingsEvent

    data class HypersomniaOnsetPercentChanged(
        val percent: Int,
    ) : SettingsEvent

    data object RecalculateScores : SettingsEvent

    data class HrvBaselineChanged(
        val text: String,
    ) : SettingsEvent

    data object HrvBaselineCleared : SettingsEvent

    data class RhrBaselineChanged(
        val text: String,
    ) : SettingsEvent

    data object RhrBaselineCleared : SettingsEvent

    data class CoreMergeGapMinutesChanged(
        val minutes: Int,
    ) : SettingsEvent

    data class SupplementalCutoffMinutesOfDayChanged(
        val minutes: Int,
    ) : SettingsEvent

    data class MinimumCountedSleepSegmentMinutesChanged(
        val minutes: Int,
    ) : SettingsEvent

    data class SupplementalArchitectureCoveragePercentChanged(
        val percent: Int,
    ) : SettingsEvent

    data class SyncPreferenceChanged(
        val pref: SyncPreference,
    ) : SettingsEvent

    data class SyncIntervalChanged(
        val hours: Int,
    ) : SettingsEvent

    data class BackgroundSyncToggled(
        val enabled: Boolean,
    ) : SettingsEvent

    data class BackgroundSyncIntervalChanged(
        val minutes: Int,
    ) : SettingsEvent

    data class MaxHeartRateChanged(
        val text: String,
    ) : SettingsEvent

    data class AutoCalculateMaxHrChanged(
        val enabled: Boolean,
    ) : SettingsEvent

    data class ManualZoneEditingChanged(
        val enabled: Boolean,
    ) : SettingsEvent

    data class ZonePercentagesChanged(
        val z1Min: Float,
        val z1Max: Float,
        val z2Max: Float,
        val z3Max: Float,
        val z4Max: Float,
    ) : SettingsEvent

    data class ZoneBpmsChanged(
        val z1Min: Int,
        val z1Max: Int,
        val z2Max: Int,
        val z3Max: Int,
        val z4Max: Int,
    ) : SettingsEvent

    data class BirthdayChanged(
        val date: LocalDate,
    ) : SettingsEvent

    data class GenderChanged(
        val gender: Gender?,
    ) : SettingsEvent

    data class HeightChanged(
        val heightCm: Float?,
    ) : SettingsEvent

    data class HrvOptimalThresholdChanged(
        val value: Float,
    ) : SettingsEvent

    data class HrvWarningThresholdChanged(
        val value: Float,
    ) : SettingsEvent

    data class RhrOptimalThresholdChanged(
        val value: Float,
    ) : SettingsEvent

    data class RhrWarningThresholdChanged(
        val value: Float,
    ) : SettingsEvent

    data class BodyTempElevatedThresholdChanged(
        val value: Float,
    ) : SettingsEvent

    data class RestingHrPercentileChanged(
        val percentile: Int,
    ) : SettingsEvent

    data class RestingHrWindowChanged(
        val window: RestingHrWindow,
    ) : SettingsEvent

    data class ConsistencyThresholdChanged(
        val minutes: Int,
    ) : SettingsEvent

    data class ConsistencyEvaluationDaysChanged(
        val days: Int,
    ) : SettingsEvent

    data class ConsistencyBaselineDaysChanged(
        val days: Int,
    ) : SettingsEvent

    data class RasScalingFactorChanged(
        val value: Float,
    ) : SettingsEvent

    data object ResetRasScalingFactor : SettingsEvent

    data class StepGoalChanged(
        val steps: Int,
    ) : SettingsEvent

    data class HrrToleranceSecondsChanged(
        val value: Int,
    ) : SettingsEvent

    data class AppThemeChanged(
        val theme: AppTheme,
    ) : SettingsEvent

    data class DynamicColorEnabledChanged(
        val enabled: Boolean,
    ) : SettingsEvent

    data class FallbackThemeColorChanged(
        val color: FallbackThemeColor,
    ) : SettingsEvent

    data object CreateLocalBackup : SettingsEvent

    data class RestoreLocalBackup(
        val file: BackupFileInfo,
    ) : SettingsEvent

    data object RestoreConfirmed : SettingsEvent

    data object RestoreDismissed : SettingsEvent

    data object DismissBackupError : SettingsEvent

    data class DeleteLocalBackup(
        val file: BackupFileInfo,
    ) : SettingsEvent

    data class ChangeBackupDirectory(
        val path: String,
    ) : SettingsEvent

    data class BackupScheduleChanged(
        val schedule: BackupSchedule,
    ) : SettingsEvent

    data class RetentionDaysEnabledChanged(
        val enabled: Boolean,
    ) : SettingsEvent

    data class RetentionDaysChanged(
        val days: Int,
    ) : SettingsEvent

    data object OpenSetPasswordDialog : SettingsEvent

    data object DismissSetPasswordDialog : SettingsEvent

    data class UpdateBackupPassword(
        val raw: String,
        val autoStartBackup: Boolean = false,
    ) : SettingsEvent

    data class VerifyBackupPassword(
        val test: String,
    ) : SettingsEvent

    data object ClearPasswordVerificationResult : SettingsEvent

    data object ResyncHealthConnect : SettingsEvent

    data class PhysiologyProfileChanged(
        val profile: PhysiologyProfile,
    ) : SettingsEvent

    data class Vo2MaxSourceModeChanged(
        val mode: Vo2MaxSourceMode,
    ) : SettingsEvent

    data class Vo2MaxEstimationMethodChanged(
        val method: Vo2MaxEstimationMethod,
    ) : SettingsEvent

    data class CircadianThresholdOverrideChanged(
        val minutes: Int?,
    ) : SettingsEvent

    data object DismissThresholdError : SettingsEvent

    data object AboutDismissed : SettingsEvent

    data class TrimpModelChanged(
        val model: TrimpModel,
    ) : SettingsEvent

    data class BanisterMultiplierChanged(
        val value: Float,
    ) : SettingsEvent

    data class ChengBetaChanged(
        val value: Float,
    ) : SettingsEvent

    data class ItrimBChanged(
        val value: Float,
    ) : SettingsEvent

    data object ResetTrimpToProfileDefaults : SettingsEvent

    data class ResidualFatigueHalfLifeChanged(
        val hours: Float,
    ) : SettingsEvent

    data class ResidualFatigueGainChanged(
        val value: Float,
    ) : SettingsEvent

    data object ResetFatigueToDefaults : SettingsEvent

    data class TrainingReadinessScaleChanged(
        val scale: Float,
    ) : SettingsEvent

    data class TrainingReadinessLoadBalanceWeightChanged(
        val weight: Float,
    ) : SettingsEvent

    data object ResetTrainingReadinessToDefaults : SettingsEvent

    data object RecalculateTrainingReadiness : SettingsEvent

    data class UnitSystemChanged(
        val unitSystem: app.readylytics.health.core.model.data.preferences.UnitSystem,
    ) : SettingsEvent

    data class WeekStartDayChanged(
        val weekStartDay: java.time.DayOfWeek,
    ) : SettingsEvent

    data class CustomPaletteEnabledChanged(
        val enabled: Boolean,
    ) : SettingsEvent

    data class CustomSecondaryColorChanged(
        val color: Long,
    ) : SettingsEvent

    data class CustomTertiaryColorChanged(
        val color: Long,
    ) : SettingsEvent

    data class CustomPrimaryColorChanged(
        val color: Long,
    ) : SettingsEvent

    data class StrainLoadSourceModeChanged(
        val mode: LoadSourceMode,
    ) : SettingsEvent

    data class RasSourceModeChanged(
        val mode: LoadSourceMode,
    ) : SettingsEvent

    data class DashboardGlobalDisplayModeApplyRequested(
        val mode: DashboardCardDisplayMode,
    ) : SettingsEvent

    data class DashboardGlobalDisplayModeConfirmed(
        val dontShowAgain: Boolean,
    ) : SettingsEvent

    data object DashboardGlobalDisplayModeDialogDismissed : SettingsEvent

    data object DashboardGlobalDisplayModeResetRequested : SettingsEvent

    data object WorkoutDetailLayoutsResetConfirmed : SettingsEvent
}
