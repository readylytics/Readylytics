package app.readylytics.health.core.model.domain.validation

import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import java.time.Clock

object SettingsValidators {
    const val MIN_BIRTH_YEAR = 1900

    fun birthdayDateRule(clock: Clock): BirthdayDateRule = BirthdayDateRule(clock)

    fun birthdayBounds(clock: Clock): BirthdayBounds = BirthdayBounds.at(clock)

    val HRV_BASELINE_RULE = IntRangeRule(1, 500, "HRV: 1–500 ms")
    val RHR_BASELINE_RULE = IntRangeRule(30, 100, "RHR: 30–100 bpm")
    val CORE_MERGE_GAP_MINUTES_RULE = IntStepRangeRule(30, 240, 30, "Merge gap: 30–240 min in 30-minute steps")
    val SUPPLEMENTAL_CUTOFF_MINUTES_OF_DAY_RULE =
        IntStepRangeRule(840, 1380, 30, "Cutoff: 14:00–23:00 in 30-minute steps")
    val MINIMUM_COUNTED_SLEEP_SEGMENT_MINUTES_RULE =
        IntStepRangeRule(5, 60, 5, "Minimum segment: 5–60 min in 5-minute steps")
    val SUPPLEMENTAL_ARCHITECTURE_COVERAGE_PERCENT_RULE =
        IntStepRangeRule(25, 100, 5, "Architecture coverage: 25–100% in 5% steps")
    val HYPERSOMNIA_ONSET_PERCENT_RULE =
        IntStepRangeRule(
            SettingsDefaults.MIN_HYPERSOMNIA_ONSET_PERCENT,
            SettingsDefaults.MAX_HYPERSOMNIA_ONSET_PERCENT,
            SettingsDefaults.HYPERSOMNIA_ONSET_PERCENT_STEP,
            "Oversleep penalty: 100–125% in 5% steps",
        )

    val MAX_HEART_RATE_RULE = IntRangeRule(100, 250, "Max HR: 100–250 bpm")
    val HEART_RATE_RULE = IntRangeRule(1, 220, "HR: 1–220 bpm")

    // Heart rate zone validation
    val HEART_RATE_ZONE_RULE = IntRangeRule(1, 220, "HR: 1–220 bpm")
    val HRR_TOLERANCE_RULE = HrrToleranceRule()

    // Height in centimeters (120–250)
    val HEIGHT_CM_RULE = FloatRangeRule(120f, 250f, "Height: 120–250 cm")

    // Sleeping HR percentile (1–15)
    val RESTING_HR_PERCENTILE_RULE = IntRangeRule(1, 15, "Percentile: 1–15")

    // Resting HR window around waking
    val RESTING_HR_WINDOW_RULE = RestingHrWindowRule()

    // Step goal
    val STEP_GOAL_RULE = StepGoalRule()

    // Sleep goal and bedtime consistency
    val GOAL_SLEEP_HOURS_RULE = FloatRangeRule(4f, 12f, "Sleep goal: 4–12 hours")
    val CONSISTENCY_THRESHOLD_MINUTES_RULE = IntRangeRule(0, 90, "Consistency: 0–90 min")
    val CONSISTENCY_EVALUATION_DAYS_RULE = IntRangeRule(3, 14, "Evaluation: 3–14 days")
    val CONSISTENCY_BASELINE_DAYS_RULE = IntRangeRule(3, 30, "Baseline: 3–30 days")

    // Data retention days
    val RETENTION_DAYS_RULE = RetentionDaysRule()

    // Sync interval hours (1–24)
    val SYNC_INTERVAL_HOURS_RULE = SyncIntervalHoursRule()

    // RAS scaling factor (0.1–0.3)
    val RAS_SCALING_FACTOR_RULE = RasScalingFactorRule()

    // HRV optimal/warning thresholds (0.8–1.2)
    val HRV_OPTIMAL_THRESHOLD_RULE = FloatRangeRule(1.0f, 1.2f, "HRV: 1.0–1.2")
    val HRV_WARNING_THRESHOLD_RULE = FloatRangeRule(0.8f, 1.0f, "HRV: 0.8–1.0")

    // RHR optimal/warning thresholds (0.8–1.2)
    val RHR_OPTIMAL_THRESHOLD_RULE = FloatRangeRule(0.8f, 1.0f, "RHR: 0.8–1.0")
    val RHR_WARNING_THRESHOLD_RULE = FloatRangeRule(1.0f, 1.2f, "RHR: 1.0–1.2")

    // Body temperature elevated-deviation threshold (0.25–1.5°C, 0.25°C steps)
    val BODY_TEMP_ELEVATED_THRESHOLD_RULE = FloatRangeRule(0.25f, 1.5f, "Threshold: 0.25–1.5°C")

    // TRIMP parameters
    val TRIMP_BANISTER_MULTIPLIER_RULE = TrimpParameterRule(0.5f, 2.5f, "Multiplier: 0.5–2.5")
    val TRIMP_CHENG_BETA_RULE = TrimpParameterRule(0.04f, 0.12f, "Beta: 0.04–0.12")
    val TRIMP_ITRIMP_B_FACTOR_RULE = TrimpParameterRule(1.0f, 4.5f, "B Factor: 1.0–4.5")

    // Residual Fatigue model parameters
    val FATIGUE_HALF_LIFE_RULE =
        FloatRangeRule(
            SettingsDefaults.MIN_RESIDUAL_FATIGUE_HALF_LIFE_HOURS,
            SettingsDefaults.MAX_RESIDUAL_FATIGUE_HALF_LIFE_HOURS,
            "Half-life: 6–96 hours",
        )
    val FATIGUE_GAIN_RULE =
        FloatRangeRule(
            SettingsDefaults.MIN_RESIDUAL_FATIGUE_GAIN,
            SettingsDefaults.MAX_RESIDUAL_FATIGUE_GAIN,
            "Gain: 0.1–5.0",
        )
    val TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE_RULE =
        FloatRangeRule(
            SettingsDefaults.MIN_TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE,
            SettingsDefaults.MAX_TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE,
            "Training readiness scale: 75–175",
        )
    val TRAINING_READINESS_LOAD_BALANCE_WEIGHT_RULE =
        FloatRangeRule(
            SettingsDefaults.MIN_TRAINING_READINESS_LOAD_BALANCE_WEIGHT,
            SettingsDefaults.MAX_TRAINING_READINESS_LOAD_BALANCE_WEIGHT,
            "Training readiness load balance: 0.8–1.0",
        )

    // Domain validators for measured/calculated values
    val HRV_BOUNDS_VALIDATOR = HrvBoundsValidator()
    val RHR_BOUNDS_VALIDATOR = RhrBoundsValidator()
    val SLEEP_DURATION_VALIDATOR = SleepDurationValidator()
    val SLEEP_EFFICIENCY_VALIDATOR = SleepEfficiencyValidator()
    val SLEEP_ARCHITECTURE_VALIDATOR = SleepArchitectureValidator()
}
