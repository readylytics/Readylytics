package app.readylytics.health.core.model.domain.scoring

/**
 * What daily scoring reads from a stored workout. Deliberately partial: it must never be written
 * back as a whole row. Changes go through model-TRIMP updates keyed by [id].
 */
data class ScoringWorkout(
    val id: String,
    val startTime: Long,
    val endTime: Long,
    val exerciseType: String,
    val deviceName: String? = null,
    val modelTrimp: Float? = null,
    val modelTrimpQuality: String? = null,
    val modelTrimpSourceRevision: Long? = null,
    val modelTrimpSnapshotId: String? = null,
    val modelTrimpAlgorithmRevision: Int? = null,
)
