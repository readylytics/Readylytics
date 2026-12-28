package app.readylytics.health.core.model.domain.scoring

/** Model TRIMP to store on one workout, with the provenance that decides whether it is still valid. */
data class WorkoutModelTrimpUpdate(
    val workoutId: String,
    val modelTrimp: Float?,
    val quality: WorkoutHrQuality = WorkoutHrQuality.RAW,
    val sourceRevision: Long = 0L,
    val scoringSnapshotId: String = "",
    val algorithmRevision: Int = 1,
)
