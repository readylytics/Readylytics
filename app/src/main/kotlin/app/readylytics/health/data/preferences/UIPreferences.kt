package app.readylytics.health.data.preferences

import androidx.datastore.core.DataStore
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import java.time.DayOfWeek
import javax.inject.Inject

internal class UIPreferences
    @Inject
    constructor(
        private val dataStore: DataStore<UserPreferencesProto>,
    ) {
        suspend fun updateAboutDismissed(dismissed: Boolean) {
            dataStore.updateData { it.toBuilder().setAboutDismissed(dismissed).build() }
        }

        suspend fun updateBulkDisplayModeNoticeDismissed(dismissed: Boolean) {
            dataStore.updateData { it.toBuilder().setBulkDisplayModeNoticeDismissed(dismissed).build() }
        }

        suspend fun updateLastGlobalDisplayMode(mode: DashboardCardDisplayMode?) {
            dataStore.updateData {
                it
                    .toBuilder()
                    .setLastGlobalDisplayMode(
                        when (mode) {
                            DashboardCardDisplayMode.VALUE ->
                                DashboardCardDisplayModeProto.DASHBOARD_CARD_DISPLAY_MODE_VALUE
                            DashboardCardDisplayMode.GAUGE ->
                                DashboardCardDisplayModeProto.DASHBOARD_CARD_DISPLAY_MODE_GAUGE
                            DashboardCardDisplayMode.BAR ->
                                DashboardCardDisplayModeProto.DASHBOARD_CARD_DISPLAY_MODE_BAR
                            DashboardCardDisplayMode.TREND ->
                                DashboardCardDisplayModeProto.DASHBOARD_CARD_DISPLAY_MODE_TREND
                            DashboardCardDisplayMode.DAILY_BARS ->
                                DashboardCardDisplayModeProto.DASHBOARD_CARD_DISPLAY_MODE_DAILY_BARS
                            null -> DashboardCardDisplayModeProto.DASHBOARD_CARD_DISPLAY_MODE_UNSET
                        },
                    ).build()
            }
        }

        suspend fun updateUnitSystem(unitSystem: UnitSystem) {
            dataStore.updateData {
                it
                    .toBuilder()
                    .setUnitSystem(
                        when (unitSystem) {
                            UnitSystem.METRIC -> UnitSystemProto.UNIT_METRIC
                            UnitSystem.IMPERIAL -> UnitSystemProto.UNIT_IMPERIAL
                        },
                    ).build()
            }
        }

        suspend fun updateWeekStartDay(day: DayOfWeek) {
            dataStore.updateData { it.toBuilder().setWeekStartDay(day.toProto()).build() }
        }
    }
