package app.readylytics.health.di

import app.readylytics.health.core.healthconnect.domain.sync.ForegroundSyncController
import app.readylytics.health.core.model.domain.scoring.RecomputeToday
import app.readylytics.health.core.model.domain.sync.ForegroundSyncGateway
import app.readylytics.health.core.model.domain.sync.HealthDataRefresh
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.model.domain.sync.ScoringZoneChanger
import app.readylytics.health.core.model.domain.sync.ScoringZoneStore
import app.readylytics.health.core.model.domain.user.UserProfileActions
import app.readylytics.health.core.scoring.domain.recompute.RecomputeTodayUseCase
import app.readylytics.health.data.preferences.DataStoreScoringZoneStore
import app.readylytics.health.data.sync.HealthDataRefreshAdapter
import app.readylytics.health.domain.user.UserUseCase
import app.readylytics.health.domain.zone.ChangeScoringZoneUseCase
import app.readylytics.health.workers.HistoricalResyncControllerImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class FeaturePortModule {
    @Binds
    @Singleton
    abstract fun bindForegroundSyncGateway(impl: ForegroundSyncController): ForegroundSyncGateway

    @Binds
    @Singleton
    abstract fun bindHealthDataRefresh(impl: HealthDataRefreshAdapter): HealthDataRefresh

    @Binds
    @Singleton
    abstract fun bindHistoricalResyncController(impl: HistoricalResyncControllerImpl): HistoricalResyncController

    @Binds
    @Singleton
    abstract fun bindUserProfileActions(impl: UserUseCase): UserProfileActions

    @Binds
    abstract fun bindScoringZoneChanger(impl: ChangeScoringZoneUseCase): ScoringZoneChanger

    @Binds
    internal abstract fun bindScoringZoneStore(impl: DataStoreScoringZoneStore): ScoringZoneStore

    @Binds
    @Singleton
    abstract fun bindRecomputeToday(impl: RecomputeTodayUseCase): RecomputeToday
}
