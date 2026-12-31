package app.readylytics.health.feature.settings.data

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.ui.components.settings.RetentionSlider
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsActionButton
import app.readylytics.health.feature.settings.SettingsEvent
import app.readylytics.health.feature.settings.UIState
import app.readylytics.health.feature.settings.common.resyncGateEnabled

@Composable
fun DataManagementSection(
    uiState: UIState,
    isResyncing: Boolean,
    onEvent: (SettingsEvent) -> Unit,
    onSyncEvent: (SettingsEvent) -> Unit,
) {
    val controlsEnabled = resyncGateEnabled(isResyncing)
    Column {
        RetentionSlider(
            enabled = uiState.retentionDaysEnabled,
            retentionDays = uiState.retentionDays,
            onEnabledChanged = { onEvent(SettingsEvent.RetentionDaysEnabledChanged(it)) },
            onRetentionDaysChanged = { onEvent(SettingsEvent.RetentionDaysChanged(it)) },
            showEnableToggle = true,
            modifier = Modifier.fillMaxWidth(),
        )

        SettingsActionButton(
            text = stringResource(R.string.resync_button_label),
            description = stringResource(R.string.resync_button_description),
            onClick = { onSyncEvent(SettingsEvent.ResyncHealthConnect) },
            enabled = controlsEnabled,
            isInProgress = isResyncing,
        )
    }
}
