package app.readylytics.health.core.model.domain.backup

import java.io.InputStream

/** Replaces the stored health data with the contents of a backup document. */
interface HealthDataSnapshotSink {
    /**
     * Clears, loads and verifies in one transaction: on any failure the previous data is untouched.
     *
     * [openSnapshot] is called more than once, because parent rows are loaded in a first pass and
     * their children in a second. Each stream is closed here. [operationId] marks the replaced
     * database as belonging to a restore that still has follow-up steps to run.
     */
    suspend fun replaceHealthData(
        openSnapshot: () -> InputStream,
        validated: ValidatedBackupInventory,
        operationId: String? = null,
    )
}
