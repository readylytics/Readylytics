package app.readylytics.health.di

import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.scoring.domain.scoring.CompositeScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.RasSourceModeBootstrapUseCase
import app.readylytics.health.core.scoring.domain.scoring.ScoringCalculator
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Bindings for `core:scoring`, which as a JVM module can't contain Hilt modules itself. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ScoringModule {
    @Binds
    @Singleton
    abstract fun bindScoringCalculator(impl: CompositeScoringCalculator): ScoringCalculator

    companion object {
        @Provides
        @Singleton
        fun provideRasSourceModeBootstrapUseCase(
            settingsRepository: SettingsRepository,
            scoringHistoryRepository: ScoringHistoryRepository,
        ): RasSourceModeBootstrapUseCase = RasSourceModeBootstrapUseCase(settingsRepository, scoringHistoryRepository)
    }
}
