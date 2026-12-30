package app.readylytics.health.core.model.domain.repository

import app.readylytics.health.core.model.domain.model.DomainHeartRateSample
import app.readylytics.health.core.model.domain.model.HrMinuteBucketRow
import app.readylytics.health.core.model.domain.scoring.ScoringWorkout
import app.readylytics.health.core.model.domain.scoring.WorkoutHrQuality

data class LoadedWorkoutSamples(
    val samples: List<DomainHeartRateSample>,
    val quality: WorkoutHrQuality,
)

/** Heart rate for workout metrics and the everyday-HR load. No minute is returned twice. */
interface ScoringHeartRateSource {
    suspend fun loadExerciseHrSamples(workouts: List<ScoringWorkout>): List<DomainHeartRateSample>

    suspend fun loadWorkoutSamplesWithQuality(
        workout: ScoringWorkout,
        hotSamples: List<DomainHeartRateSample>,
    ): LoadedWorkoutSamples

    suspend fun loadMergedMinuteBuckets(
        dayStartMs: Long,
        dayEndMs: Long,
    ): List<HrMinuteBucketRow>
}
