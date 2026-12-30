package app.readylytics.health.core.database.di

import app.readylytics.health.core.database.data.repository.BodyMetricsDataLoader
import app.readylytics.health.core.database.data.repository.ScoringDayDataLoader
import app.readylytics.health.core.database.data.repository.ScoringHeartRateDataLoader
import app.readylytics.health.core.database.data.repository.ScoringSeriesLoader
import app.readylytics.health.core.model.domain.repository.ScoringBodyMetricsSource
import app.readylytics.health.core.model.domain.repository.ScoringDayStore
import app.readylytics.health.core.model.domain.repository.ScoringHeartRateSource
import app.readylytics.health.core.model.domain.repository.ScoringSeriesSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ScoringInputBindingsModule {
    @Binds
    @Singleton
    abstract fun bindScoringDayStore(impl: ScoringDayDataLoader): ScoringDayStore

    @Binds
    @Singleton
    abstract fun bindScoringSeriesSource(impl: ScoringSeriesLoader): ScoringSeriesSource

    @Binds
    @Singleton
    abstract fun bindScoringHeartRateSource(impl: ScoringHeartRateDataLoader): ScoringHeartRateSource

    @Binds
    @Singleton
    abstract fun bindScoringBodyMetricsSource(impl: BodyMetricsDataLoader): ScoringBodyMetricsSource
}
