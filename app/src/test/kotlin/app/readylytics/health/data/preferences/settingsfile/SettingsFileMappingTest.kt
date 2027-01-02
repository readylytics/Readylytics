package app.readylytics.health.data.preferences.settingsfile

import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.BackgroundSyncInterval
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.data.preferences.Gender
import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.data.preferences.SyncPreference
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.preferences.Vo2MaxEstimationMethod
import app.readylytics.health.core.model.domain.preferences.Vo2MaxSourceMode
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.scoring.TrimpModel
import org.junit.Test
import java.lang.reflect.Modifier
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class SettingsFileMappingTest {
    private val clock = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC)
    private val defaults = UserPreferences()

    @Test
    fun `every setting is in the file, unless it is listed here as belonging to one device`() {
        val exported = changed.toSettingsFile(circadianThresholdMinutes = null, SettingsFileLayouts())

        val imported = exported.applyTo(defaults, clock)

        fields().forEach { field ->
            val name = field.name
            if (name in NOT_IN_FILE) {
                assertEquals(field.get(defaults), field.get(imported), "$name must not be imported")
            } else {
                assertNotEquals(field.get(defaults), field.get(changed), "give $name a value other than its default")
                assertEquals(field.get(changed), field.get(imported), "$name is lost")
            }
        }
    }

    @Test
    fun `a file without values changes nothing but the settings that can be unset`() {
        val imported = emptyFile.applyTo(changed, clock)

        assertEquals(
            changed.copy(
                gender = null,
                heightCm = null,
                hrvBaselineOverride = null,
                rhrBaselineOverride = null,
                primaryDeviceName = null,
                deviceByDataType = emptyMap(),
                lastGlobalDisplayMode = null,
            ),
            imported,
        )
    }

    @Test
    fun `values out of range keep the current setting`() {
        val file =
            emptyFile.copy(
                profile = SettingsFileProfile(birthDate = "2999-01-01", heightCm = 9_999f),
                heartRate =
                    SettingsFileHeartRate(
                        maxHeartRate = 20,
                        restingHrPercentile = 101,
                        restingHrMinutesBeforeWaking = -5,
                        hrvBaselineOverride = -1f,
                        rhrBaselineOverride = Float.NaN,
                    ),
                sleep =
                    SettingsFileSleep(
                        goalSleepHours = Float.POSITIVE_INFINITY,
                        consistencyEvaluationDays = 0,
                        consistencyBaselineDays = 999,
                    ),
                scoring = SettingsFileScoring(banisterMultiplier = -3f, stepGoal = -1),
                data =
                    SettingsFileData(
                        backgroundSyncIntervalMinutes = 1,
                        retentionDays = 0,
                        primaryDeviceName = changed.primaryDeviceName,
                        deviceByDataType = changed.deviceByDataType + ("UNKNOWN_TYPE" to "Watch"),
                    ),
            )

        val imported = file.applyTo(changed, clock)

        assertEquals(changed.copy(gender = null, lastGlobalDisplayMode = null), imported)
    }

    @Test
    fun `zone limits are taken over only as a complete rising set`() {
        listOf(
            listOf(100, 120, 140, 160),
            listOf(100, 120, 120, 160, 180),
            listOf(100, 120, 140, 160, 251),
            listOf(0, 120, 140, 160, 180),
        ).forEach { limits ->
            val file = emptyFile.copy(heartRate = SettingsFileHeartRate(zoneLimitsBpm = limits))
            assertEquals(defaults.zone4MaxBpm, file.applyTo(defaults, clock).zone4MaxBpm, "$limits")
        }
    }

    @Test
    fun `an unreadable birth date does not count as configured`() {
        val file = emptyFile.copy(profile = SettingsFileProfile(birthDate = "15.06.1990"))

        val imported = file.applyTo(defaults, clock)

        assertNull(imported.birthDate)
        assertEquals(false, imported.isBirthdayConfigured)
    }

    private fun fields() =
        UserPreferences::class.java.declaredFields
            .filterNot { Modifier.isStatic(it.modifiers) }
            .onEach { it.isAccessible = true }

    private companion object {
        val emptyFile = SettingsFile(format = SETTINGS_FILE_FORMAT, version = SETTINGS_FILE_VERSION)

        val NOT_IN_FILE =
            setOf(
                "lastSyncTimestamp",
                "age", // derived from the birth date
                "aboutDismissed",
                "installDate",
                "circadianThresholdOverride", // ciphertext of this device; exported as minutes
                "scoringZoneId",
                "deviceChangeNoticeDismissed",
                "bulkDisplayModeNoticeDismissed",
                "scoringVersion",
                "lastRecalcSleepScoreWeightProfile",
                "lastRecalcGoalSleepHours",
                "lastRecalcHypersomniaOnsetPercent",
                "trimpNormalizationMigrated",
                "lastAppliedTrainingReadinessResidualFatigueScale",
                "lastAppliedTrainingReadinessLoadBalanceWeight",
                "selectedWorkoutRepairCompleted",
            )

        val changed =
            UserPreferences(
                syncPreference = SyncPreference.entries.first { it != SettingsDefaults.SYNC_PREFERENCE },
                syncIntervalHours = 12,
                hrvBaselineOverride = 61f,
                rhrBaselineOverride = 52f,
                goalSleepHours = 7.25f,
                maxHeartRate = 177,
                autoCalculateMaxHr = !SettingsDefaults.AUTO_CALCULATE_MAX_HR,
                manualZoneEditing = !SettingsDefaults.MANUAL_ZONE_EDITING,
                zone1MinPercent = 0.41f,
                zone1MaxPercent = 0.52f,
                zone2MaxPercent = 0.63f,
                zone3MaxPercent = 0.74f,
                zone4MaxPercent = 0.85f,
                zone1MinBpm = 91,
                zone1MaxBpm = 112,
                zone2MaxBpm = 131,
                zone3MaxBpm = 149,
                zone4MaxBpm = 168,
                birthDate = "1984-02-29",
                isBirthdayConfigured = true,
                gender = Gender.FEMALE,
                heightCm = 171.5f,
                hrvOptimalThreshold = SettingsDefaults.HRV_OPTIMAL_THRESHOLD + 0.01f,
                hrvWarningThreshold = SettingsDefaults.HRV_WARNING_THRESHOLD + 0.01f,
                rhrOptimalThreshold = SettingsDefaults.RHR_OPTIMAL_THRESHOLD + 0.01f,
                rhrWarningThreshold = SettingsDefaults.RHR_WARNING_THRESHOLD + 0.01f,
                restingHrPercentile = SettingsDefaults.RESTING_HR_PERCENTILE + 1,
                restingHrWindow = RestingHrWindow(45, 15),
                appTheme = AppTheme.entries.first { it != SettingsDefaults.APP_THEME },
                consistencyThresholdMinutes = 42,
                consistencyEvaluationDays = 9,
                consistencyBaselineDays = 23,
                hrrToleranceSeconds = SettingsDefaults.HRR_TOLERANCE_SECONDS + 1,
                rasScalingFactor = SettingsDefaults.RAS_SCALING_FACTOR + 0.01f,
                stepGoal = 12_500,
                retentionDaysEnabled = !SettingsDefaults.RETENTION_DAYS_ENABLED,
                retentionDays = SettingsDefaults.RETENTION_DAYS + 1,
                physiologyProfile = PhysiologyProfile.entries.first { it != SettingsDefaults.PHYSIOLOGY_PROFILE },
                dynamicColorEnabled = !SettingsDefaults.DYNAMIC_COLOR_ENABLED,
                fallbackThemeColor = FallbackThemeColor.entries.first { it != SettingsDefaults.FALLBACK_THEME_COLOR },
                trimpModel = TrimpModel.entries.first { it != SettingsDefaults.TRIMP_MODEL },
                banisterMultiplier = PhysiologyProfile.ACTIVE.banisterMultiplier + 0.01f,
                chengBeta = PhysiologyProfile.ACTIVE.defaultChengBeta + 0.01f,
                itrimB = PhysiologyProfile.ACTIVE.defaultItrimB + 0.01f,
                primaryDeviceName = "Watch",
                deviceByDataType = mapOf(HealthDataType.entries.first().name to "Ring"),
                unitSystem = UnitSystem.entries.first { it != SettingsDefaults.UNIT_SYSTEM },
                weekStartDay = DayOfWeek.entries.first { it != SettingsDefaults.WEEK_START_DAY },
                backgroundSyncEnabled = !SettingsDefaults.BACKGROUND_SYNC_ENABLED,
                backgroundSyncIntervalMinutes =
                    BackgroundSyncInterval.entries
                        .first { it != SettingsDefaults.BACKGROUND_SYNC_INTERVAL }
                        .minutes,
                isCustomPaletteEnabled = !SettingsDefaults.IS_CUSTOM_PALETTE_ENABLED,
                customPrimaryColor = 0xFF010203,
                customSecondaryColor = 0xFF040506,
                customTertiaryColor = 0xFF070809,
                lastGlobalDisplayMode = DashboardCardDisplayMode.GAUGE,
                strainLoadSourceMode =
                    LoadSourceMode.entries.first { it != SettingsDefaults.STRAIN_LOAD_SOURCE_MODE },
                rasSourceMode = LoadSourceMode.entries.first { it != SettingsDefaults.RAS_SOURCE_MODE },
                coreMergeGapMinutes = SettingsDefaults.CORE_MERGE_GAP_MINUTES + 30,
                supplementalCutoffMinutesOfDay = SettingsDefaults.SUPPLEMENTAL_CUTOFF_MINUTES_OF_DAY + 30,
                minimumCountedSleepSegmentMinutes = SettingsDefaults.MINIMUM_COUNTED_SLEEP_SEGMENT_MINUTES + 5,
                supplementalArchitectureCoveragePercent =
                    SettingsDefaults.SUPPLEMENTAL_ARCHITECTURE_COVERAGE_PERCENT + 5,
                bodyTempElevatedThresholdCelsius = SettingsDefaults.BODY_TEMP_ELEVATED_THRESHOLD_CELSIUS + 0.1f,
                sleepScoreWeightProfile =
                    SleepScoreWeightProfile.entries.first { it != SleepScoreWeightProfile.DEFAULT },
                hypersomniaOnsetPercent = SettingsDefaults.HYPERSOMNIA_ONSET_PERCENT - 5,
                residualFatigueHalfLifeHours = SettingsDefaults.RESIDUAL_FATIGUE_HALF_LIFE_HOURS + 1f,
                residualFatigueGain = SettingsDefaults.RESIDUAL_FATIGUE_GAIN + 0.01f,
                trainingReadinessResidualFatigueScale =
                    SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE + 1f,
                trainingReadinessLoadBalanceWeight = SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT - 0.01f,
                vo2MaxSourceMode = Vo2MaxSourceMode.entries.first { it != Vo2MaxSourceMode.AUTO },
                vo2MaxEstimationMethod =
                    Vo2MaxEstimationMethod.entries.first { it != Vo2MaxEstimationMethod.HR_RATIO },
            )
    }
}
