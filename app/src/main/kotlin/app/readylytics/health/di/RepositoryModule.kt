package app.readylytics.health.di

import app.readylytics.health.core.model.domain.dashboard.CardConfigurationRepository
import app.readylytics.health.core.model.domain.preferences.CircadianThresholdPreferences
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.model.domain.sleep.SleepLayoutRepository
import app.readylytics.health.core.model.domain.sync.HealthChangeTokenStore
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.core.model.domain.vitals.VitalsLayoutRepository
import app.readylytics.health.core.model.domain.workouts.WorkoutDetailLayoutRepository
import app.readylytics.health.core.model.domain.workouts.WorkoutsLayoutRepository
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringRepositoryImpl
import app.readylytics.health.data.preferences.CardConfigurationRepositoryImpl
import app.readylytics.health.data.preferences.DataStoreCircadianThresholdPreferences
import app.readylytics.health.data.preferences.HealthChangeTokenStoreImpl
import app.readylytics.health.data.preferences.ResyncCheckpointStoreImpl
import app.readylytics.health.data.preferences.SettingsRepository
import app.readylytics.health.data.preferences.SleepLayoutRepositoryImpl
import app.readylytics.health.data.preferences.VitalsLayoutRepositoryImpl
import app.readylytics.health.data.preferences.WorkoutDetailLayoutRepositoryImpl
import app.readylytics.health.data.preferences.WorkoutsLayoutRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindScoringRepository(impl: ScoringRepositoryImpl): ScoringRepository

    @Binds
    @Singleton
    abstract fun bindHealthChangeTokenStore(impl: HealthChangeTokenStoreImpl): HealthChangeTokenStore

    @Binds
    @Singleton
    abstract fun bindResyncCheckpointStore(impl: ResyncCheckpointStoreImpl): ResyncCheckpointStore

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(
        impl: SettingsRepository,
    ): app.readylytics.health.core.model.domain.preferences.SettingsRepository

    @Binds
    @Singleton
    abstract fun bindCircadianThresholdPreferences(
        impl: DataStoreCircadianThresholdPreferences,
    ): CircadianThresholdPreferences

    @Binds
    @Singleton
    abstract fun bindCardConfigurationRepository(impl: CardConfigurationRepositoryImpl): CardConfigurationRepository

    @Binds
    @Singleton
    abstract fun bindVitalsLayoutRepository(impl: VitalsLayoutRepositoryImpl): VitalsLayoutRepository

    @Binds
    @Singleton
    abstract fun bindSleepLayoutRepository(impl: SleepLayoutRepositoryImpl): SleepLayoutRepository

    @Binds
    @Singleton
    abstract fun bindWorkoutsLayoutRepository(impl: WorkoutsLayoutRepositoryImpl): WorkoutsLayoutRepository

    @Binds
    @Singleton
    abstract fun bindWorkoutDetailLayoutRepository(
        impl: WorkoutDetailLayoutRepositoryImpl,
    ): WorkoutDetailLayoutRepository
}
