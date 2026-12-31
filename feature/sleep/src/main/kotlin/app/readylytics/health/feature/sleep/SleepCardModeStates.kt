package app.readylytics.health.feature.sleep

import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.sleep.SleepCardCatalog
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardId
import app.readylytics.health.core.model.domain.sleep.SleepTopCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepTopCardId
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricHistory
import app.readylytics.health.core.ui.components.metriccard.cardModeState

internal fun topCardModeState(
    config: SleepTopCardConfiguration,
    isEditing: Boolean,
    history: UniversalMetricHistory?,
    onDisplayModeChanged: (SleepTopCardId, DashboardCardDisplayMode) -> Unit,
) = cardModeState(
    spec = SleepCardCatalog.topCardSpec(config.cardId),
    requested = SleepCardCatalog.requestedTopCardMode(config),
    isEditing = isEditing,
    history = history,
    onModeSelected = { onDisplayModeChanged(config.cardId, it) },
)

internal fun metricCardModeState(
    config: SleepMetricCardConfiguration,
    isEditing: Boolean,
    onDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode) -> Unit,
    history: UniversalMetricHistory? = null,
) = cardModeState(
    spec = SleepCardCatalog.metricCardSpec(config.cardId),
    requested = SleepCardCatalog.requestedMetricCardMode(config),
    isEditing = isEditing,
    history = history,
    onModeSelected = { onDisplayModeChanged(config.cardId, it) },
)
