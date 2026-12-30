package app.readylytics.health.feature.sleep

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.layout.LayoutManagementDelegate
import app.readylytics.health.core.model.domain.sleep.SleepChartConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepChartId
import app.readylytics.health.core.model.domain.sleep.SleepLayoutRepository
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardId
import app.readylytics.health.core.model.domain.sleep.SleepTopCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepTopCardId
import app.readylytics.health.feature.sleep.overview.createSleepChartStateFlow
import app.readylytics.health.feature.sleep.overview.createSleepMetricCardStateFlow
import app.readylytics.health.feature.sleep.overview.createSleepTopCardStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn

@Immutable
data class SleepLayoutState(
    val sleepTopCardConfigurations: List<SleepTopCardConfiguration> = SettingsDefaults.DEFAULT_SLEEP_TOP_CARDS,
    val isManagingSleepTopCards: Boolean = false,
    val sleepChartConfigurations: List<SleepChartConfiguration> = SettingsDefaults.DEFAULT_SLEEP_CHARTS,
    val isManagingSleepCharts: Boolean = false,
    val sleepMetricCardConfigurations: List<SleepMetricCardConfiguration> = SettingsDefaults.DEFAULT_SLEEP_METRIC_CARDS,
    val isManagingSleepMetricCards: Boolean = false,
) {
    val isManagingSleepLayout: Boolean
        get() = isManagingSleepTopCards || isManagingSleepCharts || isManagingSleepMetricCards
}

class SleepLayoutDelegate(
    sleepLayoutRepository: SleepLayoutRepository,
    scope: CoroutineScope,
) {
    private val sleepTopCardManagementDelegate =
        LayoutManagementDelegate(
            defaultConfigurations = SettingsDefaults.DEFAULT_SLEEP_TOP_CARDS,
            persist = sleepLayoutRepository::updateSleepTopCardConfigurations,
            scope = scope,
            withVisibility = { config, visible -> config.copy(isVisible = visible) },
            withPosition = { config, pos -> config.copy(position = pos) },
            withDisplayMode = { config, mode -> config.copy(requestedDisplayMode = mode) },
        )

    private val sleepChartManagementDelegate =
        LayoutManagementDelegate(
            defaultConfigurations = SettingsDefaults.DEFAULT_SLEEP_CHARTS,
            persist = sleepLayoutRepository::updateSleepChartConfigurations,
            scope = scope,
            withVisibility = { config, visible -> config.copy(isVisible = visible) },
            withPosition = { config, pos -> config.copy(position = pos) },
        )

    private val sleepMetricCardManagementDelegate =
        LayoutManagementDelegate(
            defaultConfigurations = SettingsDefaults.DEFAULT_SLEEP_METRIC_CARDS,
            persist = sleepLayoutRepository::updateSleepMetricCardConfigurations,
            scope = scope,
            withVisibility = { config, visible -> config.copy(isVisible = visible) },
            withPosition = { config, pos -> config.copy(position = pos) },
            withDisplayMode = { config, mode -> config.copy(requestedDisplayMode = mode) },
        )

    internal val sleepTopCardStateFlow =
        createSleepTopCardStateFlow(
            delegate = sleepTopCardManagementDelegate,
            repository = sleepLayoutRepository,
        ).distinctUntilChanged()

    internal val sleepChartStateFlow =
        createSleepChartStateFlow(
            delegate = sleepChartManagementDelegate,
            repository = sleepLayoutRepository,
        ).distinctUntilChanged()

    internal val sleepMetricCardStateFlow =
        createSleepMetricCardStateFlow(
            delegate = sleepMetricCardManagementDelegate,
            repository = sleepLayoutRepository,
        ).distinctUntilChanged()

    val layoutStateFlow: StateFlow<SleepLayoutState> =
        combine(
            sleepTopCardStateFlow,
            sleepChartStateFlow,
            sleepMetricCardStateFlow,
        ) { topCardState, chartState, metricCardState ->
            SleepLayoutState(
                sleepTopCardConfigurations = topCardState.topCardConfigurations,
                isManagingSleepTopCards = topCardState.isManagingTopCards,
                sleepChartConfigurations = chartState.chartConfigurations,
                isManagingSleepCharts = chartState.isManagingCharts,
                sleepMetricCardConfigurations = metricCardState.metricCardConfigurations,
                isManagingSleepMetricCards = metricCardState.isManagingMetricCards,
            )
        }.distinctUntilChanged()
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = SleepLayoutState(),
            )

    /** Enters edit mode with the current layout, or saves the pending changes when already in it. */
    fun toggleSleepLayoutManagement() {
        val current = layoutStateFlow.value
        if (current.isManagingSleepLayout) {
            sleepTopCardManagementDelegate.saveChanges()
            sleepChartManagementDelegate.saveChanges()
            sleepMetricCardManagementDelegate.saveChanges()
        } else {
            sleepTopCardManagementDelegate.enterEditMode(current.sleepTopCardConfigurations)
            sleepChartManagementDelegate.enterEditMode(current.sleepChartConfigurations)
            sleepMetricCardManagementDelegate.enterEditMode(current.sleepMetricCardConfigurations)
        }
    }

    fun onCancelSleepLayoutManagement() {
        sleepTopCardManagementDelegate.cancelChanges()
        sleepChartManagementDelegate.cancelChanges()
        sleepMetricCardManagementDelegate.cancelChanges()
    }

    fun onResetSleepLayoutToDefaults() {
        sleepTopCardManagementDelegate.onResetToDefaults()
        sleepChartManagementDelegate.onResetToDefaults()
        sleepMetricCardManagementDelegate.onResetToDefaults()
    }

    fun onToggleSleepTopCardVisibility(
        cardId: SleepTopCardId,
        visible: Boolean,
    ) {
        sleepTopCardManagementDelegate.onToggleVisibility(
            layoutStateFlow.value.sleepTopCardConfigurations,
            cardId,
            visible,
        )
    }

    fun onReorderSleepTopCards(newOrder: List<SleepTopCardConfiguration>) {
        sleepTopCardManagementDelegate.onReorder(
            layoutStateFlow.value.sleepTopCardConfigurations,
            newOrder,
        )
    }

    fun onToggleSleepChartVisibility(
        chartId: SleepChartId,
        visible: Boolean,
    ) {
        sleepChartManagementDelegate.onToggleVisibility(
            layoutStateFlow.value.sleepChartConfigurations,
            chartId,
            visible,
        )
    }

    fun onReorderSleepCharts(newOrder: List<SleepChartConfiguration>) {
        sleepChartManagementDelegate.onReorder(
            layoutStateFlow.value.sleepChartConfigurations,
            newOrder,
        )
    }

    fun onToggleSleepMetricCardVisibility(
        cardId: SleepMetricCardId,
        visible: Boolean,
    ) {
        sleepMetricCardManagementDelegate.onToggleVisibility(
            layoutStateFlow.value.sleepMetricCardConfigurations,
            cardId,
            visible,
        )
    }

    fun onReorderSleepMetricCards(newOrder: List<SleepMetricCardConfiguration>) {
        sleepMetricCardManagementDelegate.onReorder(
            layoutStateFlow.value.sleepMetricCardConfigurations,
            newOrder,
        )
    }

    fun onDisplayModeChanged(
        topCardId: SleepTopCardId? = null,
        metricCardId: SleepMetricCardId? = null,
        mode: DashboardCardDisplayMode?,
    ) {
        topCardId?.let { sleepTopCardManagementDelegate.onDisplayModeChanged(it, mode) }
        metricCardId?.let { sleepMetricCardManagementDelegate.onDisplayModeChanged(it, mode) }
    }
}
