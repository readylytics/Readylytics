package app.readylytics.health.core.database.data.mapper

import app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity
import app.readylytics.health.core.model.domain.scoring.ScoringWorkout

object ScoringWorkoutMapper {
    fun toDomain(entity: WorkoutRecordEntity): ScoringWorkout =
        ScoringWorkout(
            id = entity.id,
            startTime = entity.startTime,
            endTime = entity.endTime,
            exerciseType = entity.exerciseType,
            deviceName = entity.deviceName,
            modelTrimp = entity.modelTrimp,
            modelTrimpQuality = entity.modelTrimpQuality,
            modelTrimpSourceRevision = entity.modelTrimpSourceRevision,
            modelTrimpSnapshotId = entity.modelTrimpSnapshotId,
            modelTrimpAlgorithmRevision = entity.modelTrimpAlgorithmRevision,
        )
}
