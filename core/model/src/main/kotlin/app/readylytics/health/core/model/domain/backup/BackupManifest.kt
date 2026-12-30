package app.readylytics.health.core.model.domain.backup

import kotlinx.serialization.Serializable

/** Identifies the state of the health data a snapshot was taken from. */
@Serializable
data class BackupSnapshotIdentity(
    val sourceGeneration: Long,
    val scoringSnapshotId: String,
    val schemaVersion: Int,
    val exportedAtEpochMs: Long,
)

@Serializable
data class BackupManifest(
    val schemaVersion: Int,
    val exportedAt: String,
    val rowCounts: Map<String, Int>,
    val sourceGeneration: Long = 0L,
    val scoringSnapshotId: String = "",
)

data class ValidatedBackupInventory(
    val manifest: BackupManifest,
    val declaredCounts: Map<String, Long>,
    val observedCounts: Map<String, Long>,
)
