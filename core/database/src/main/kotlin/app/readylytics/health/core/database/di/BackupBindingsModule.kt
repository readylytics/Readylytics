package app.readylytics.health.core.database.di

import app.readylytics.health.core.database.data.backup.BackupStreamWriter
import app.readylytics.health.core.database.data.backup.RestoreDatabaseOperations
import app.readylytics.health.core.database.data.backup.RestoreInventoryValidator
import app.readylytics.health.core.database.data.backup.RoomBackupCoverageInspector
import app.readylytics.health.core.database.data.backup.RoomMaintenanceMarkerStore
import app.readylytics.health.core.model.domain.backup.BackupCoverageInspector
import app.readylytics.health.core.model.domain.backup.HealthDataSnapshotInspector
import app.readylytics.health.core.model.domain.backup.HealthDataSnapshotSink
import app.readylytics.health.core.model.domain.backup.HealthDataSnapshotSource
import app.readylytics.health.core.model.domain.sync.MaintenanceMarkerStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BackupBindingsModule {
    @Binds
    @Singleton
    abstract fun bindHealthDataSnapshotSource(impl: BackupStreamWriter): HealthDataSnapshotSource

    @Binds
    @Singleton
    abstract fun bindHealthDataSnapshotInspector(impl: RestoreInventoryValidator): HealthDataSnapshotInspector

    @Binds
    @Singleton
    abstract fun bindHealthDataSnapshotSink(impl: RestoreDatabaseOperations): HealthDataSnapshotSink

    @Binds
    @Singleton
    abstract fun bindBackupCoverageInspector(impl: RoomBackupCoverageInspector): BackupCoverageInspector

    @Binds
    @Singleton
    abstract fun bindMaintenanceMarkerStore(impl: RoomMaintenanceMarkerStore): MaintenanceMarkerStore
}
