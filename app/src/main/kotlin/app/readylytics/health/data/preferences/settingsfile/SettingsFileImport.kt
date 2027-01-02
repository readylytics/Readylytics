package app.readylytics.health.data.preferences.settingsfile

import app.readylytics.health.core.model.data.preferences.BackgroundSyncInterval
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.validation.SettingsValidators
import java.time.Clock
import kotlin.math.roundToInt

private const val MAX_ZONE_BPM = 250

/** [current] with every usable value of this file; see [SettingsFile] for what happens to the others. */
internal fun SettingsFile.applyTo(
    current: UserPreferences,
    clock: Clock,
): UserPreferences =
    current
        .withProfile(profile, clock)
        .withHeartRate(heartRate)
        .withZoneLimits(heartRate)
        .withThresholds(heartRate)
        .withSleep(sleep)
        .withScoring(scoring)
        .withDisplay(display)
        .withData(data)

private fun UserPreferences.withProfile(
    file: SettingsFileProfile,
    clock: Clock,
): UserPreferences {
    val birthday = file.birthDate?.let(::parseDate)?.takeIf { it in SettingsValidators.birthdayBounds(clock) }
    return copy(
        birthDate = birthday?.toString() ?: birthDate,
        isBirthdayConfigured = birthday != null || isBirthdayConfigured,
        gender = file.gender,
        heightCm = file.heightCm.orKeepOptional(heightCm, SettingsValidators.HEIGHT_CM_RULE::accepts),
        physiologyProfile = file.physiologyProfile ?: physiologyProfile,
    )
}

private fun UserPreferences.withHeartRate(file: SettingsFileHeartRate) =
    copy(
        maxHeartRate = file.maxHeartRate.orKeep(maxHeartRate, SettingsValidators.MAX_HEART_RATE_RULE),
        autoCalculateMaxHr = file.autoCalculateMaxHr ?: autoCalculateMaxHr,
        manualZoneEditing = file.manualZoneEditing ?: manualZoneEditing,
        restingHrPercentile =
            file.restingHrPercentile.orKeep(restingHrPercentile, SettingsValidators.RESTING_HR_PERCENTILE_RULE),
        restingHrWindow =
            RestingHrWindow(
                file.restingHrMinutesBeforeWaking ?: restingHrWindow.beforeMinutes,
                file.restingHrMinutesAfterWaking ?: restingHrWindow.afterMinutes,
            ).takeIf { it.isValid } ?: restingHrWindow,
        hrrToleranceSeconds =
            file.hrrToleranceSeconds.orKeep(
                hrrToleranceSeconds,
                SettingsValidators.HRR_TOLERANCE_RULE,
            ),
    )

private fun UserPreferences.withZoneLimits(file: SettingsFileHeartRate): UserPreferences {
    val percent = file.zoneLimitsPercent?.takeIf { it.isRisingWithin(0f..1f) }
    val bpm = file.zoneLimitsBpm?.takeIf { it.isRisingWithin(1..MAX_ZONE_BPM) }
    return copy(
        zone1MinPercent = percent?.get(0) ?: zone1MinPercent,
        zone1MaxPercent = percent?.get(1) ?: zone1MaxPercent,
        zone2MaxPercent = percent?.get(2) ?: zone2MaxPercent,
        zone3MaxPercent = percent?.get(3) ?: zone3MaxPercent,
        zone4MaxPercent = percent?.get(4) ?: zone4MaxPercent,
        zone1MinBpm = bpm?.get(0) ?: zone1MinBpm,
        zone1MaxBpm = bpm?.get(1) ?: zone1MaxBpm,
        zone2MaxBpm = bpm?.get(2) ?: zone2MaxBpm,
        zone3MaxBpm = bpm?.get(3) ?: zone3MaxBpm,
        zone4MaxBpm = bpm?.get(4) ?: zone4MaxBpm,
    )
}

private fun UserPreferences.withThresholds(file: SettingsFileHeartRate) =
    copy(
        hrvBaselineOverride =
            file.hrvBaselineOverride.orKeepOptional(hrvBaselineOverride) {
                it.isFinite() && SettingsValidators.HRV_BASELINE_RULE.accepts(it.roundToInt())
            },
        rhrBaselineOverride =
            file.rhrBaselineOverride.orKeepOptional(rhrBaselineOverride) {
                it.isFinite() && SettingsValidators.RHR_BASELINE_RULE.accepts(it.roundToInt())
            },
        hrvOptimalThreshold =
            file.hrvOptimalThreshold.orKeep(hrvOptimalThreshold, SettingsValidators.HRV_OPTIMAL_THRESHOLD_RULE),
        hrvWarningThreshold =
            file.hrvWarningThreshold.orKeep(hrvWarningThreshold, SettingsValidators.HRV_WARNING_THRESHOLD_RULE),
        rhrOptimalThreshold =
            file.rhrOptimalThreshold.orKeep(rhrOptimalThreshold, SettingsValidators.RHR_OPTIMAL_THRESHOLD_RULE),
        rhrWarningThreshold =
            file.rhrWarningThreshold.orKeep(rhrWarningThreshold, SettingsValidators.RHR_WARNING_THRESHOLD_RULE),
        bodyTempElevatedThresholdCelsius =
            file.bodyTempElevatedThresholdCelsius.orKeep(
                bodyTempElevatedThresholdCelsius,
                SettingsValidators.BODY_TEMP_ELEVATED_THRESHOLD_RULE,
            ),
    )

private fun UserPreferences.withSleep(file: SettingsFileSleep) =
    copy(
        goalSleepHours = file.goalSleepHours.orKeep(goalSleepHours, SettingsValidators.GOAL_SLEEP_HOURS_RULE),
        sleepScoreWeightProfile = file.scoreWeightProfile ?: sleepScoreWeightProfile,
        hypersomniaOnsetPercent =
            file.hypersomniaOnsetPercent.orKeep(
                hypersomniaOnsetPercent,
                SettingsValidators.HYPERSOMNIA_ONSET_PERCENT_RULE,
            ),
        consistencyThresholdMinutes =
            file.consistencyThresholdMinutes.orKeep(
                consistencyThresholdMinutes,
                SettingsValidators.CONSISTENCY_THRESHOLD_MINUTES_RULE,
            ),
        consistencyEvaluationDays =
            file.consistencyEvaluationDays.orKeep(
                consistencyEvaluationDays,
                SettingsValidators.CONSISTENCY_EVALUATION_DAYS_RULE,
            ),
        consistencyBaselineDays =
            file.consistencyBaselineDays.orKeep(
                consistencyBaselineDays,
                SettingsValidators.CONSISTENCY_BASELINE_DAYS_RULE,
            ),
        coreMergeGapMinutes =
            file.coreMergeGapMinutes.orKeep(coreMergeGapMinutes, SettingsValidators.CORE_MERGE_GAP_MINUTES_RULE),
        supplementalCutoffMinutesOfDay =
            file.supplementalCutoffMinutesOfDay.orKeep(
                supplementalCutoffMinutesOfDay,
                SettingsValidators.SUPPLEMENTAL_CUTOFF_MINUTES_OF_DAY_RULE,
            ),
        minimumCountedSleepSegmentMinutes =
            file.minimumCountedSegmentMinutes.orKeep(
                minimumCountedSleepSegmentMinutes,
                SettingsValidators.MINIMUM_COUNTED_SLEEP_SEGMENT_MINUTES_RULE,
            ),
        supplementalArchitectureCoveragePercent =
            file.supplementalArchitectureCoveragePercent.orKeep(
                supplementalArchitectureCoveragePercent,
                SettingsValidators.SUPPLEMENTAL_ARCHITECTURE_COVERAGE_PERCENT_RULE,
            ),
    )

private fun UserPreferences.withScoring(file: SettingsFileScoring) =
    copy(
        trimpModel = file.trimpModel ?: trimpModel,
        banisterMultiplier =
            file.banisterMultiplier.orKeep(banisterMultiplier, SettingsValidators.TRIMP_BANISTER_MULTIPLIER_RULE),
        chengBeta = file.chengBeta.orKeep(chengBeta, SettingsValidators.TRIMP_CHENG_BETA_RULE),
        itrimB = file.itrimB.orKeep(itrimB, SettingsValidators.TRIMP_ITRIMP_B_FACTOR_RULE),
        rasScalingFactor = file.rasScalingFactor.orKeep(rasScalingFactor, SettingsValidators.RAS_SCALING_FACTOR_RULE),
        strainLoadSourceMode = file.strainLoadSourceMode ?: strainLoadSourceMode,
        rasSourceMode = file.rasSourceMode ?: rasSourceMode,
        residualFatigueHalfLifeHours =
            file.residualFatigueHalfLifeHours.orKeep(
                residualFatigueHalfLifeHours,
                SettingsValidators.FATIGUE_HALF_LIFE_RULE,
            ),
        residualFatigueGain =
            file.residualFatigueGain.orKeep(
                residualFatigueGain,
                SettingsValidators.FATIGUE_GAIN_RULE,
            ),
        trainingReadinessResidualFatigueScale =
            file.trainingReadinessResidualFatigueScale.orKeep(
                trainingReadinessResidualFatigueScale,
                SettingsValidators.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE_RULE,
            ),
        trainingReadinessLoadBalanceWeight =
            file.trainingReadinessLoadBalanceWeight.orKeep(
                trainingReadinessLoadBalanceWeight,
                SettingsValidators.TRAINING_READINESS_LOAD_BALANCE_WEIGHT_RULE,
            ),
        vo2MaxSourceMode = file.vo2MaxSourceMode ?: vo2MaxSourceMode,
        vo2MaxEstimationMethod = file.vo2MaxEstimationMethod ?: vo2MaxEstimationMethod,
        stepGoal = file.stepGoal.orKeep(stepGoal, SettingsValidators.STEP_GOAL_RULE),
    )

private fun UserPreferences.withDisplay(file: SettingsFileDisplay) =
    copy(
        appTheme = file.appTheme ?: appTheme,
        dynamicColorEnabled = file.dynamicColorEnabled ?: dynamicColorEnabled,
        fallbackThemeColor = file.fallbackThemeColor ?: fallbackThemeColor,
        isCustomPaletteEnabled = file.isCustomPaletteEnabled ?: isCustomPaletteEnabled,
        customPrimaryColor = file.customPrimaryColor ?: customPrimaryColor,
        customSecondaryColor = file.customSecondaryColor ?: customSecondaryColor,
        customTertiaryColor = file.customTertiaryColor ?: customTertiaryColor,
        unitSystem = file.unitSystem ?: unitSystem,
        weekStartDay = file.weekStartDay ?: weekStartDay,
        lastGlobalDisplayMode = file.lastGlobalDisplayMode,
    )

private fun UserPreferences.withData(file: SettingsFileData) =
    copy(
        syncPreference = file.syncPreference ?: syncPreference,
        syncIntervalHours =
            file.syncIntervalHours.orKeep(syncIntervalHours, SettingsValidators.SYNC_INTERVAL_HOURS_RULE),
        backgroundSyncEnabled = file.backgroundSyncEnabled ?: backgroundSyncEnabled,
        backgroundSyncIntervalMinutes =
            file.backgroundSyncIntervalMinutes
                ?.takeIf { minutes -> BackgroundSyncInterval.entries.any { it.minutes == minutes } }
                ?: backgroundSyncIntervalMinutes,
        retentionDaysEnabled = file.retentionDaysEnabled ?: retentionDaysEnabled,
        retentionDays = file.retentionDays.orKeep(retentionDays, SettingsValidators.RETENTION_DAYS_RULE),
        primaryDeviceName = file.primaryDeviceName?.takeIf { it.isNotBlank() },
        deviceByDataType =
            file.deviceByDataType.filter { (type, device) ->
                device.isNotBlank() && HealthDataType.entries.any { it.name == type }
            },
    )
