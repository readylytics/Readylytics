package app.readylytics.health.core.model.domain.dashboard

fun CardId.displayName(): String =
    when (this) {
        CardId.SLEEP_SCORE -> "Sleep Score"
        CardId.READINESS -> "Readiness"
        CardId.STEPS -> "Steps"
        CardId.HRV -> "Heart Rate Variability"
        CardId.SLEEP_RHR -> "Sleep HR"
        CardId.SLEEP_DURATION -> "Sleep Duration"
        CardId.SLEEP_ARCHITECTURE -> "Sleep Architecture"
        CardId.STRAIN_RATIO -> "Strain Ratio"
        CardId.RAS_DAILY -> "RAS Daily"
        CardId.CIRCADIAN_CONSISTENCY -> "Circadian Consistency"
        CardId.RESTING_HR -> "Resting Heart Rate"
        CardId.RECOVERY_INDEX -> "Recovery Index"
        CardId.ACUTE_CHRONIC_RATIO -> "Acute/Chronic Ratio"
        CardId.SLEEP_EFFICIENCY -> "Sleep Efficiency"
        CardId.HEART_RATE -> "Heart Rate"
        CardId.WEIGHT -> "Weight"
        CardId.BODY_FAT -> "Body Fat"
        CardId.BLOOD_PRESSURE -> "Blood Pressure"
        CardId.OXYGEN_SATURATION -> "Oxygen Saturation"
        CardId.AI_RECOMMENDATION -> "AI Training Recommendation"
        CardId.BODY_TEMPERATURE -> "Body Temperature"
        CardId.INSIGHTS -> "Insights"
        CardId.RESIDUAL_FATIGUE -> "Residual Fatigue"
        CardId.TRAINING_READINESS -> "Training Readiness"
        CardId.CARDIO_FITNESS -> "Cardio Fitness"
        CardId.TSB -> "Training Stress Balance"
        // Internal fallback only: the real UI label for this card comes from the app-owned
        // title override supplied to CardManagementBottomSheet, never from this value.
        CardId.WORKOUT_RECOMMENDATION -> "Workout Recommendation"
    }
