package app.readylytics.health.core.model.domain.backup

import java.io.OutputStream

/** Writes the stored health data as one backup document. */
interface HealthDataSnapshotSource {
    /** Schema version of the running database, stamped into every new backup. */
    val schemaVersion: Int

    /** Generation of the data a snapshot taken now would contain. */
    suspend fun sourceGeneration(): Long

    /**
     * Streams header, [preferencesJson] and every backed-up table to [output], which stays open.
     * [onPageWritten] is called with the table name after each page.
     */
    suspend fun writeSnapshot(
        output: OutputStream,
        identity: BackupSnapshotIdentity,
        preferencesJson: String,
        onPageWritten: (suspend (tableName: String) -> Unit)? = null,
    )
}
