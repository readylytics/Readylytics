package app.readylytics.health.core.model.domain.model

import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationSnapshot
import java.time.LocalDate

data class DailySummary(
    val date: LocalDate,
    val sleepScore: Float? = null,
    val nocturnalHrv: Int? = null,
    val sleepDurationMinutes: Int? = null,
    val deepSleepPercent: Float? = null,
    val remSleepPercent: Float? = null,
    val hrvBaseline: Int? = null,
    /** Wake-up resting HR: median HR around the end of the core sleep. Never the sleeping HR. */
    val restingHeartRate: Int? = null,
    /** [restingHeartRate] divided by its own baseline [rhrBpm]; null without a personal baseline. */
    val restingHrRatio: Float? = null,
    /** Low percentile of the HR during core sleep. Drives [zRhr], restoration and recovery flags. */
    val sleepingHeartRate: Int? = null,
    val stepCount: Int? = null,
    val zLnHrv: Float? = null,
    /** Z-score of [sleepingHeartRate] against [sleepingHrBaselineBpm] (the name predates the wake-up RHR). */
    val zRhr: Float? = null,
    val recoveryFlags: Set<RecoveryFlag> = emptySet(),
    val hrvSigma: Float? = null,
    val readinessResult: ReadinessResult = ReadinessResult.EMPTY,
    val sRest: Float? = null,
    val isCalibrating: Boolean = false,
    val weightKg: Float? = null,
    val bodyFatPercent: Float? = null,
    val bloodPressureSystolic: Int? = null,
    val bloodPressureDiastolic: Int? = null,
    val avgSleepingSpo2: Float? = null,
    val avgSleepingBodyTemp: Float? = null,
    val hrvMuMssd: Float? = null,
    val hrvSigmaMssd: Float? = null,
    /** Frozen baseline and spread of [restingHeartRate] (wake-up RHR). */
    val rhrBpm: Float? = null,
    val rhrSigma: Float? = null,
    /** Frozen baseline and spread of [sleepingHeartRate]. */
    val sleepingHrBaselineBpm: Float? = null,
    val sleepingHrSigma: Float? = null,
    val baselineCalculatedAtDate: LocalDate? = null,
    val hrMax: Float? = null,
    val snapshotProfile: String? = null,
    val snapshotCalibrationPhase: String? = null,
    val hrvSigmaPrior: Float? = null,
    val rasScalingFactor: Float? = null,
    val baselineObservationCount: Int? = null,
    val trimpWorkoutOnly: Float? = null,
    val trimpEverydayHr: Float? = null,
    val rasWorkoutOnly: Float? = null,
    val rasEverydayHr: Float? = null,
    val totalRasWorkoutOnly: Float? = null,
    val totalRasEverydayHr: Float? = null,
    val atlWorkoutOnly: Float? = null,
    val atlEverydayHr: Float? = null,
    val ctlWorkoutOnly: Float? = null,
    val ctlEverydayHr: Float? = null,
    val strainRatioWorkoutOnly: Float? = null,
    val strainRatioEverydayHr: Float? = null,
    val loadScoreWorkoutOnly: Float? = null,
    val loadScoreEverydayHr: Float? = null,
    val readinessWorkoutOnly: Float? = null,
    val readinessEverydayHr: Float? = null,
    val everydayCoverageMinutes: Int? = null,
    val everydayLoadConfidence: String? = null,
    val supplementalSleepDurationMinutes: Int? = null,
    val napCount: Int? = null,
    val residualFatigue: Float? = null,
    val acuteLoadRecovery: Float? = null,
    val trainingLoadReadinessWorkoutOnly: Float? = null,
    val trainingLoadReadinessEverydayHr: Float? = null,
    val trainingReadinessWorkoutOnly: Float? = null,
    val trainingReadinessEverydayHr: Float? = null,
    val vo2Max: Float? = null,
    val vo2MaxSource: String? = null,
    // Null means "not calculated yet" (never assembled, or migrated from a pre-recommendation row)
    // -- distinct from a `CALIBRATING`/other unavailable decision, which is an assembled snapshot
    // that just found nothing to recommend. Presentation must not conflate the two.
    val workoutRecommendation: WorkoutRecommendationSnapshot? = null,
)
