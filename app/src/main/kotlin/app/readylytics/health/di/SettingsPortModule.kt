package app.readylytics.health.di

import app.readylytics.health.core.model.domain.preferences.AboutPreferences
import app.readylytics.health.core.model.domain.preferences.BackupSettings
import app.readylytics.health.core.model.domain.preferences.DeviceSettings
import app.readylytics.health.core.model.domain.preferences.DisplaySettings
import app.readylytics.health.core.model.domain.preferences.HeartRateZoneSettings
import app.readylytics.health.core.model.domain.preferences.PhysiologySettings
import app.readylytics.health.core.model.domain.preferences.SleepSettings
import app.readylytics.health.core.model.domain.preferences.SyncSettings
import app.readylytics.health.core.model.domain.preferences.ThresholdSettings
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.data.preferences.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsPortModule {
    @Binds
    @Singleton
    abstract fun bindUserPreferencesReader(impl: SettingsRepository): UserPreferencesReader

    @Binds
    @Singleton
    abstract fun bindAboutPreferences(impl: SettingsRepository): AboutPreferences

    @Binds
    @Singleton
    abstract fun bindPhysiologySettings(impl: SettingsRepository): PhysiologySettings

    @Binds
    @Singleton
    abstract fun bindHeartRateZoneSettings(impl: SettingsRepository): HeartRateZoneSettings

    @Binds
    @Singleton
    abstract fun bindSleepSettings(impl: SettingsRepository): SleepSettings

    @Binds
    @Singleton
    abstract fun bindThresholdSettings(impl: SettingsRepository): ThresholdSettings

    @Binds
    @Singleton
    abstract fun bindDisplaySettings(impl: SettingsRepository): DisplaySettings

    @Binds
    @Singleton
    abstract fun bindSyncSettings(impl: SettingsRepository): SyncSettings

    @Binds
    @Singleton
    abstract fun bindDeviceSettings(impl: SettingsRepository): DeviceSettings

    @Binds
    @Singleton
    abstract fun bindBackupSettings(impl: SettingsRepository): BackupSettings
}
