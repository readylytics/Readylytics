package app.readylytics.health.data.backup

import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.data.preferences.UserPreferencesProto
import app.readylytics.health.data.preferences.toDomainModel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock

class RestingHrWindowBackupTest {
    private val emptyLayouts =
        BackupLayoutSnapshots(
            dashboardCards = null,
            vitalsCards = null,
            vitalsCharts = null,
            sleepTopCards = null,
            sleepCharts = null,
            sleepMetricCards = null,
            workoutCards = null,
            workoutCharts = null,
            workoutHistory = null,
            workoutDetailLayouts = null,
        )

    private fun backupOf(window: RestingHrWindow) =
        buildUserPreferencesBackup(UserPreferences(restingHrWindow = window), emptyLayouts)

    private fun restore(backup: UserPreferencesBackup): RestingHrWindow =
        UserPreferencesProto
            .newBuilder()
            .apply { applyDemographicAndThresholdSettings(backup) }
            .build()
            .toDomainModel(Clock.systemUTC())
            .restingHrWindow

    @Test
    fun `window survives a backup and restore`() {
        val window = RestingHrWindow(beforeMinutes = 0, afterMinutes = 20)

        assertEquals(window, restore(backupOf(window)))
    }

    @Test
    fun `a backup from before the setting existed restores the default`() {
        val old =
            backupOf(RestingHrWindow.DEFAULT)
                .copy(restingHrWindowBeforeMinutes = null, restingHrWindowAfterMinutes = null)

        assertEquals(RestingHrWindow.DEFAULT, restore(old))
    }

    @Test
    fun `an edited backup with an invalid window restores the default`() {
        val broken = backupOf(RestingHrWindow.DEFAULT).copy(restingHrWindowBeforeMinutes = 500)

        assertEquals(RestingHrWindow.DEFAULT, restore(broken))
    }
}
