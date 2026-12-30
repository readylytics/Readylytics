package app.readylytics.health.feature.vitals.overview

import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.CardManagementDelegate
import app.readylytics.health.core.model.domain.dashboard.CardManagementEvent
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.layout.LayoutManagementDelegate
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionChecker
import app.readylytics.health.core.model.domain.vitals.VitalsChartConfiguration
import app.readylytics.health.core.model.domain.vitals.VitalsChartId
import app.readylytics.health.core.model.domain.vitals.VitalsLayoutRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Lets the user customize the cards and charts of the Vitals tab. Edits start from [currentState], which
 * already leaves out cards without the required permission.
 */
class VitalsLayoutDelegate(
    vitalsLayoutRepository: VitalsLayoutRepository,
    permissionChecker: HealthConnectPermissionChecker,
    scope: CoroutineScope,
    private val currentState: () -> VitalsUiState,
) {
    private val vitalsCardManagementDelegate =
        CardManagementDelegate(
            defaultConfigurations = SettingsDefaults.DEFAULT_VITALS_CARDS,
            persist = vitalsLayoutRepository::updateVitalsCardConfigurations,
            scope = scope,
            hasBodyTemperaturePermission = { permissionChecker.hasBodyTemperaturePermission() },
            hasOxygenSaturationPermission = { permissionChecker.hasOxygenSaturationPermission() },
        )

    private val vitalsChartManagementDelegate =
        LayoutManagementDelegate(
            defaultConfigurations = SettingsDefaults.DEFAULT_VITALS_CHARTS,
            persist = vitalsLayoutRepository::updateVitalsChartConfigurations,
            scope = scope,
            withVisibility = { config, visible -> config.copy(isVisible = visible) },
            withPosition = { config, pos -> config.copy(position = pos) },
        )

    internal val cardStateFlow =
        createVitalsCardStateFlow(
            cardManagementDelegate = vitalsCardManagementDelegate,
            vitalsLayoutRepository = vitalsLayoutRepository,
            permissionChecker = permissionChecker,
        ).distinctUntilChanged()

    internal val chartStateFlow =
        createVitalsChartStateFlow(
            chartManagementDelegate = vitalsChartManagementDelegate,
            vitalsLayoutRepository = vitalsLayoutRepository,
        ).distinctUntilChanged()

    fun toggleVitalsCardManagement() {
        if (currentState().isManagingVitalsCards) {
            vitalsCardManagementDelegate.saveChanges()
        } else {
            vitalsCardManagementDelegate.enterEditMode(currentState().vitalsCardConfigurations)
        }
    }

    fun onCancelVitalsCardManagement() {
        vitalsCardManagementDelegate.cancelChanges()
    }

    fun onToggleVitalsCardVisibility(
        cardId: CardId,
        visible: Boolean,
    ) {
        vitalsCardManagementDelegate.onToggleCardVisibility(
            currentState().vitalsCardConfigurations,
            cardId,
            visible,
        )
    }

    fun onReorderVitalsCards(newOrder: List<CardConfiguration>) {
        vitalsCardManagementDelegate.onReorderCards(
            currentState().vitalsCardConfigurations,
            newOrder,
        )
    }

    fun onVitalsCardDisplayModeChanged(
        cardId: CardId,
        mode: DashboardCardDisplayMode,
    ) {
        vitalsCardManagementDelegate.onEvent(CardManagementEvent.DisplayModeChanged(cardId, mode))
    }

    fun toggleVitalsChartManagement() {
        if (currentState().isManagingVitalsCharts) {
            vitalsChartManagementDelegate.saveChanges()
        } else {
            vitalsChartManagementDelegate.enterEditMode(currentState().vitalsChartConfigurations)
        }
    }

    fun onCancelVitalsChartManagement() {
        vitalsChartManagementDelegate.cancelChanges()
    }

    fun onToggleVitalsChartVisibility(
        chartId: VitalsChartId,
        visible: Boolean,
    ) {
        vitalsChartManagementDelegate.onToggleVisibility(
            currentState().vitalsChartConfigurations,
            chartId,
            visible,
        )
    }

    fun onReorderVitalsCharts(newOrder: List<VitalsChartConfiguration>) {
        vitalsChartManagementDelegate.onReorder(
            currentState().vitalsChartConfigurations,
            newOrder,
        )
    }

    fun onResetVitalsToDefaults() {
        vitalsCardManagementDelegate.onResetToDefaults()
        vitalsChartManagementDelegate.onResetToDefaults()
    }
}
