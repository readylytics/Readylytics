package app.readylytics.health.core.database.di

import app.readylytics.health.core.database.data.local.DataRollupManager
import app.readylytics.health.core.database.data.local.RetentionCleanup
import app.readylytics.health.core.model.domain.maintenance.HotTierRollup
import app.readylytics.health.core.model.domain.maintenance.RetentionCleaner
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Bindings for the periodic jobs that age stored records. */
@Module
@InstallIn(SingletonComponent::class)
abstract class MaintenanceBindingsModule {
    @Binds
    @Singleton
    abstract fun bindRetentionCleaner(impl: RetentionCleanup): RetentionCleaner

    @Binds
    @Singleton
    abstract fun bindHotTierRollup(impl: DataRollupManager): HotTierRollup
}
