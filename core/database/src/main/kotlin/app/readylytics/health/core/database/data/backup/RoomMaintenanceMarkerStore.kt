package app.readylytics.health.core.database.data.backup

import app.readylytics.health.core.databaseschema.data.local.dao.HealthMutationStateDao
import app.readylytics.health.core.model.domain.sync.MaintenanceMarker
import app.readylytics.health.core.model.domain.sync.MaintenanceMarkerStore
import javax.inject.Inject
import javax.inject.Singleton

internal const val DATABASE_COMMITTED_PHASE = "DATABASE_COMMITTED"

@Singleton
class RoomMaintenanceMarkerStore
    @Inject
    constructor(
        private val stateDao: HealthMutationStateDao,
    ) : MaintenanceMarkerStore {
        override suspend fun load(): MaintenanceMarker =
            stateDao.getOrCreate().let {
                MaintenanceMarker(
                    operationId = it.maintenanceOperationId,
                    databaseCommitted = it.maintenancePhase == DATABASE_COMMITTED_PHASE,
                )
            }

        override suspend fun isPending(): Boolean = stateDao.get()?.maintenanceOperationId != null

        override suspend fun clear() = stateDao.setMaintenance(null, null)
    }
