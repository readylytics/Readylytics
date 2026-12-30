package app.readylytics.health.core.database.di

import app.readylytics.health.core.database.data.local.HealthDeviceRepository
import app.readylytics.health.core.database.data.repository.RoomWorkoutRouteLookup
import app.readylytics.health.core.model.domain.repository.HealthDeviceLookup
import app.readylytics.health.core.model.domain.repository.WorkoutRouteLookup
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Bindings for narrow read-only lookups over ingested records. */
@Module
@InstallIn(SingletonComponent::class)
abstract class LookupBindingsModule {
    @Binds
    @Singleton
    abstract fun bindHealthDeviceLookup(impl: HealthDeviceRepository): HealthDeviceLookup

    @Binds
    @Singleton
    abstract fun bindWorkoutRouteLookup(impl: RoomWorkoutRouteLookup): WorkoutRouteLookup
}
