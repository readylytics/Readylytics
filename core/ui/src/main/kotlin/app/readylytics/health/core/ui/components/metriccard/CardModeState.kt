package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.dashboard.ModeSpec

/**
 * How a card is shown and how the user switches it.
 *
 * @property history behind the Trend and Daily bars modes; null for cards that offer neither.
 */
@Immutable
data class CardModeState(
    val supportedModes: List<UniversalCardDisplayMode> = listOf(UniversalCardDisplayMode.VALUE),
    val requestedMode: UniversalCardDisplayMode = UniversalCardDisplayMode.VALUE,
    val isEditing: Boolean = false,
    val history: UniversalMetricHistory? = null,
    val onModeSelected: (UniversalCardDisplayMode) -> Unit = {},
) {
    companion object {
        /** A card that is always shown in [mode]. */
        fun fixed(mode: UniversalCardDisplayMode) = CardModeState(listOf(mode), mode)
    }
}

/** The state of a card whose choice is stored as a [DashboardCardDisplayMode]. */
fun cardModeState(
    spec: ModeSpec?,
    requested: DashboardCardDisplayMode,
    isEditing: Boolean,
    history: UniversalMetricHistory?,
    onModeSelected: (DashboardCardDisplayMode) -> Unit,
) = CardModeState(
    supportedModes = spec?.supportedModes?.map { it.toUniversalMode() } ?: listOf(UniversalCardDisplayMode.VALUE),
    requestedMode = requested.toUniversalMode(),
    isEditing = isEditing,
    history = history,
    onModeSelected = { onModeSelected(it.toDashboardMode()) },
)
