package app.readylytics.health.core.model.domain.backup

import java.io.InputStream

/** Reads a backup document without changing any stored data. Both functions close the stream. */
interface HealthDataSnapshotInspector {
    /** Checks version, required tables and row counts; throws when the document is not restorable. */
    fun validate(input: InputStream): ValidatedBackupInventory

    /** The preferences section as raw JSON, or null when the document has none. */
    fun readPreferencesJson(input: InputStream): String?
}
