package app.readylytics.health.data.preferences.settingsfile

import app.readylytics.health.core.model.domain.preferences.UserPreferences

internal fun UserPreferences.toSettingsFile(
    circadianThresholdMinutes: Int?,
    layouts: SettingsFileLayouts,
): SettingsFile =
    SettingsFile(
        format = SETTINGS_FILE_FORMAT,
        version = SETTINGS_FILE_VERSION,
        profile = SettingsFileProfile(birthDate, gender, heightCm, physiologyProfile),
        heartRate = heartRateSettings(),
        sleep = sleepSettings(circadianThresholdMinutes),
        scoring = scoringSettings(),
        display = displaySettings(),
        data = dataSettings(),
        layouts = layouts,
    )

private fun UserPreferences.heartRateSettings() =
    SettingsFileHeartRate(
        maxHeartRate = maxHeartRate,
        autoCalculateMaxHr = autoCalculateMaxHr,
        manualZoneEditing = manualZoneEditing,
        zoneLimitsPercent =
            listOf(zone1MinPercent, zone1MaxPercent, zone2MaxPercent, zone3MaxPercent, zone4MaxPercent),
        zoneLimitsBpm = listOf(zone1MinBpm, zone1MaxBpm, zone2MaxBpm, zone3MaxBpm, zone4MaxBpm),
        restingHrPercentile = restingHrPercentile,
        restingHrMinutesBeforeWaking = restingHrWindow.beforeMinutes,
        restingHrMinutesAfterWaking = restingHrWindow.afterMinutes,
        hrrToleranceSeconds = hrrToleranceSeconds,
        hrvBaselineOverride = hrvBaselineOverride,
        rhrBaselineOverride = rhrBaselineOverride,
        hrvOptimalThreshold = hrvOptimalThreshold,
        hrvWarningThreshold = hrvWarningThreshold,
        rhrOptimalThreshold = rhrOptimalThreshold,
        rhrWarningThreshold = rhrWarningThreshold,
        bodyTempElevatedThresholdCelsius = bodyTempElevatedThresholdCelsius,
    )

private fun UserPreferences.sleepSettings(circadianThresholdMinutes: Int?) =
    SettingsFileSleep(
        goalSleepHours = goalSleepHours,
        scoreWeightProfile = sleepScoreWeightProfile,
        hypersomniaOnsetPercent = hypersomniaOnsetPercent,
        consistencyThresholdMinutes = consistencyThresholdMinutes,
        consistencyEvaluationDays = consistencyEvaluationDays,
        consistencyBaselineDays = consistencyBaselineDays,
        circadianThresholdMinutes = circadianThresholdMinutes,
        coreMergeGapMinutes = coreMergeGapMinutes,
        supplementalCutoffMinutesOfDay = supplementalCutoffMinutesOfDay,
        minimumCountedSegmentMinutes = minimumCountedSleepSegmentMinutes,
        supplementalArchitectureCoveragePercent = supplementalArchitectureCoveragePercent,
    )

private fun UserPreferences.scoringSettings() =
    SettingsFileScoring(
        trimpModel = trimpModel,
        banisterMultiplier = banisterMultiplier,
        chengBeta = chengBeta,
        itrimB = itrimB,
        rasScalingFactor = rasScalingFactor,
        strainLoadSourceMode = strainLoadSourceMode,
        rasSourceMode = rasSourceMode,
        residualFatigueHalfLifeHours = residualFatigueHalfLifeHours,
        residualFatigueGain = residualFatigueGain,
        trainingReadinessResidualFatigueScale = trainingReadinessResidualFatigueScale,
        trainingReadinessLoadBalanceWeight = trainingReadinessLoadBalanceWeight,
        vo2MaxSourceMode = vo2MaxSourceMode,
        vo2MaxEstimationMethod = vo2MaxEstimationMethod,
        stepGoal = stepGoal,
    )

private fun UserPreferences.displaySettings() =
    SettingsFileDisplay(
        appTheme = appTheme,
        dynamicColorEnabled = dynamicColorEnabled,
        fallbackThemeColor = fallbackThemeColor,
        isCustomPaletteEnabled = isCustomPaletteEnabled,
        customPrimaryColor = customPrimaryColor,
        customSecondaryColor = customSecondaryColor,
        customTertiaryColor = customTertiaryColor,
        unitSystem = unitSystem,
        weekStartDay = weekStartDay,
        lastGlobalDisplayMode = lastGlobalDisplayMode,
    )

private fun UserPreferences.dataSettings() =
    SettingsFileData(
        syncPreference = syncPreference,
        syncIntervalHours = syncIntervalHours,
        backgroundSyncEnabled = backgroundSyncEnabled,
        backgroundSyncIntervalMinutes = backgroundSyncIntervalMinutes,
        retentionDaysEnabled = retentionDaysEnabled,
        retentionDays = retentionDays,
        primaryDeviceName = primaryDeviceName,
        deviceByDataType = deviceByDataType,
    )
