package app.readylytics.health.feature.settings.data

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.ui.components.DropdownPreferenceItem
import app.readylytics.health.core.ui.components.SectionHeader
import app.readylytics.health.feature.settings.DataSourceSettingsState
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsActionButton

/**
 * Lets the user pick the source device individually for each Health Connect data
 * type, grouped by category. "All devices" (the default) applies no source filter.
 */
@Composable
fun DataSourceSettingsSection(viewModel: DataSourceSettingsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Column {
        SupportingText(R.string.data_sources_description)

        HealthDataType.entries
            .groupBy { it.category }
            .forEach { (category, types) ->
                SectionHeader(stringResource(category.labelRes()))
                types.forEach { type ->
                    DeviceSelector(type = type, uiState = uiState, onDeviceSelected = viewModel::updateDevice)
                }
            }

        SettingsActionButton(
            text = stringResource(R.string.data_sources_apply_button),
            description = stringResource(R.string.data_sources_apply_description),
            onClick = { viewModel.onApply() },
            enabled = uiState.hasPendingChanges && !uiState.isResyncing,
            isInProgress = uiState.isResyncing,
        )
    }

    if (uiState.showDeviceChangeNotice) {
        DeviceChangeNoticeDialog(onAcknowledged = viewModel::onNoticeAcknowledged)
    }
}

@Composable
private fun DeviceSelector(
    type: HealthDataType,
    uiState: DataSourceSettingsState,
    onDeviceSelected: (type: HealthDataType, deviceLabel: String?) -> Unit,
) {
    val selected = uiState.deviceByDataType[type.name]
    val allDevicesLabel = stringResource(R.string.data_sources_all_devices)
    val displayNames = uiState.selectableDevices().associateWith { deviceDisplayName(it) }

    DropdownPreferenceItem(
        label = stringResource(type.labelRes()),
        selectedDisplayValue =
            when {
                selected != null -> displayNames[selected] ?: selected
                uiState.isLoadingDevices -> stringResource(R.string.data_sources_loading)
                uiState.availableDevices.isEmpty() -> stringResource(R.string.data_sources_no_devices)
                else -> allDevicesLabel
            },
        options = listOf(allDevicesLabel) + displayNames.keys,
        onOptionSelected = { choice -> onDeviceSelected(type, choice.takeIf { it != allDevicesLabel }) },
        optionLabel = { displayNames[it] ?: it },
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.spacing.medium,
                    vertical = MaterialTheme.spacing.extraSmall,
                ),
        enabled = uiState.availableDevices.isNotEmpty() || selected != null,
    )
    if (type == HealthDataType.STEPS && selected != null) {
        SupportingText(R.string.data_sources_steps_selected_attribution_note)
    }
}

/**
 * Detected devices plus the ones already chosen, so a device that was not seen recently stays
 * visible and can be selected again.
 */
private fun DataSourceSettingsState.selectableDevices(): List<String> =
    (availableDevices + deviceByDataType.values.filter { it.isNotBlank() }).distinct()

@Composable
private fun SupportingText(
    @StringRes textRes: Int,
) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.padding(
                horizontal = MaterialTheme.spacing.medium,
                vertical = MaterialTheme.spacing.extraSmall,
            ),
    )
}

@Composable
private fun DeviceChangeNoticeDialog(onAcknowledged: (dismissPermanently: Boolean) -> Unit) {
    var dontShowAgain by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onAcknowledged(dontShowAgain) },
        title = { Text(stringResource(R.string.device_change_notice_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.device_change_notice_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .toggleable(
                                value = dontShowAgain,
                                role = Role.Checkbox,
                                onValueChange = { dontShowAgain = it },
                            ).padding(top = MaterialTheme.spacing.small),
                ) {
                    Checkbox(checked = dontShowAgain, onCheckedChange = null)
                    Spacer(modifier = Modifier.width(MaterialTheme.spacing.extraSmall))
                    Text(
                        text = stringResource(R.string.device_change_notice_dont_show_again),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAcknowledged(dontShowAgain) }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.device_change_notice_confirm))
            }
        },
    )
}
