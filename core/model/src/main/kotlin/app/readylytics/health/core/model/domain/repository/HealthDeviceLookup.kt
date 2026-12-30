package app.readylytics.health.core.model.domain.repository

/** Devices the user can pick as a data source, discovered from already-ingested records. */
interface HealthDeviceLookup {
    suspend fun getAvailableDevices(): List<String>

    /** Drops the cached list so the next [getAvailableDevices] call reads fresh data. */
    fun invalidateCache()
}
