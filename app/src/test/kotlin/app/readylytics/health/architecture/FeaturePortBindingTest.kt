package app.readylytics.health.architecture

import app.readylytics.health.core.database.data.repository.SelectedDateRepository
import app.readylytics.health.core.healthconnect.domain.sync.ForegroundSyncController
import app.readylytics.health.core.model.domain.date.SelectedDateStore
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
import app.readylytics.health.core.model.domain.scoring.RecomputeToday
import app.readylytics.health.core.model.domain.sync.ForegroundSyncGateway
import app.readylytics.health.core.model.domain.sync.HealthDataRefresh
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.scoring.domain.recompute.RecomputeTodayUseCase
import app.readylytics.health.data.preferences.SettingsRepository
import app.readylytics.health.data.sync.HealthDataRefreshAdapter
import app.readylytics.health.workers.HistoricalResyncControllerImpl
import org.junit.Test
import kotlin.test.assertTrue

class FeaturePortBindingTest {
    @Test
    fun `concrete implementations satisfy feature-facing ports`() {
        assertImplements<SettingsRepository, UserPreferencesReader>()
        assertImplements<SettingsRepository, AboutPreferences>()
        assertImplements<SettingsRepository, PhysiologySettings>()
        assertImplements<SettingsRepository, HeartRateZoneSettings>()
        assertImplements<SettingsRepository, SleepSettings>()
        assertImplements<SettingsRepository, ThresholdSettings>()
        assertImplements<SettingsRepository, DisplaySettings>()
        assertImplements<SettingsRepository, SyncSettings>()
        assertImplements<SettingsRepository, DeviceSettings>()
        assertImplements<SettingsRepository, BackupSettings>()
        assertImplements<SelectedDateRepository, SelectedDateStore>()
        assertImplements<ForegroundSyncController, ForegroundSyncGateway>()
        assertImplements<HealthDataRefreshAdapter, HealthDataRefresh>()
        assertImplements<HistoricalResyncControllerImpl, HistoricalResyncController>()
        assertImplements<RecomputeTodayUseCase, RecomputeToday>()
    }

    private inline fun <reified Implementation : Any, reified Contract : Any> assertImplements() {
        assertTrue(
            Contract::class.java.isAssignableFrom(Implementation::class.java),
            "${Implementation::class.java.name} must implement ${Contract::class.java.name}",
        )
    }
}
