package app.readylytics.health.feature.settings.data

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.data.preferences.BackgroundSyncInterval
import app.readylytics.health.core.model.data.preferences.SyncPreference
import app.readylytics.health.core.ui.components.DropdownPreferenceItem
import app.readylytics.health.core.ui.components.SettingsToggleItem
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsEvent
import app.readylytics.health.feature.settings.SyncSettingsState

@Composable
fun SyncSettingsSection(
    uiState: SyncSettingsState,
    onEvent: (SettingsEvent) -> Unit,
) {
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val backgroundPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = PermissionController.createRequestPermissionResultContract(),
        ) { granted ->
            if (granted.contains(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)) {
                onEvent(SettingsEvent.BackgroundSyncToggled(true))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

    Column {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            trailingContent = {
                Switch(
                    checked = uiState.syncPreference != SyncPreference.NEVER,
                    onCheckedChange = {
                        onEvent(
                            SettingsEvent.SyncPreferenceChanged(
                                if (it) SyncPreference.ALWAYS else SyncPreference.NEVER,
                            ),
                        )
                    },
                )
            },
        ) {
            Text(
                stringResource(R.string.sync_on_app_open_label),
                style = MaterialTheme.typography.bodyLarge,
            )
        }

        SettingsToggleItem(
            label = stringResource(R.string.background_sync_label),
            description = stringResource(R.string.background_sync_description),
            checked = uiState.backgroundSyncEnabled,
            onCheckedChange = { enabled ->
                if (enabled) {
                    backgroundPermissionLauncher.launch(
                        setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND),
                    )
                } else {
                    onEvent(SettingsEvent.BackgroundSyncToggled(false))
                }
            },
        )

        AnimatedVisibility(visible = uiState.backgroundSyncEnabled) {
            BackgroundSyncIntervalItem(uiState = uiState, onEvent = onEvent)
        }
    }
}

@Composable
private fun BackgroundSyncIntervalItem(
    uiState: SyncSettingsState,
    onEvent: (SettingsEvent) -> Unit,
) {
    val intervalLabels =
        BackgroundSyncInterval.entries.associateWith { stringResource(it.labelRes()) }
    val selected = BackgroundSyncInterval.fromMinutes(uiState.backgroundSyncIntervalMinutes)
    DropdownPreferenceItem(
        label = stringResource(R.string.background_sync_interval_label),
        selectedDisplayValue = intervalLabels[selected] ?: selected.name,
        options = BackgroundSyncInterval.entries,
        onOptionSelected = { onEvent(SettingsEvent.BackgroundSyncIntervalChanged(it.minutes)) },
        optionLabel = { intervalLabels[it] ?: it.name },
        modifier =
            Modifier.padding(
                horizontal = MaterialTheme.spacing.medium,
                vertical = MaterialTheme.spacing.extraSmall,
            ),
    )
}

@StringRes
private fun BackgroundSyncInterval.labelRes(): Int =
    when (this) {
        BackgroundSyncInterval.MINUTES_15 -> R.string.background_sync_interval_15m
        BackgroundSyncInterval.HOUR_1 -> R.string.background_sync_interval_1h
        BackgroundSyncInterval.HOURS_4 -> R.string.background_sync_interval_4h
        BackgroundSyncInterval.HOURS_12 -> R.string.background_sync_interval_12h
        BackgroundSyncInterval.DAILY -> R.string.background_sync_interval_daily
    }
