package app.readylytics.health.core.model.domain.sync

/** The persisted marker that blocks health-data mutations while a backup or restore runs. */
interface MaintenanceMarkerStore {
    /** Current marker, creating the backing state when the database is new. */
    suspend fun load(): MaintenanceMarker

    /** Whether a marker is set, without creating any state. */
    suspend fun isPending(): Boolean

    suspend fun clear()
}

data class MaintenanceMarker(
    val operationId: String?,
    /** The health data was already replaced, so the restore has to be finished, not abandoned. */
    val databaseCommitted: Boolean,
)
