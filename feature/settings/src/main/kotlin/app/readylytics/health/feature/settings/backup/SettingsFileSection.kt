package app.readylytics.health.feature.settings.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.SETTINGS_FILE_MIME_TYPE
import app.readylytics.health.core.ui.common.SettingsFileMimeTypes
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.DismissibleError
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsActionButton
import app.readylytics.health.feature.settings.SettingsFileActions
import app.readylytics.health.feature.settings.SettingsFileState
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
internal fun SettingsFileSection(
    state: SettingsFileState,
    actions: SettingsFileActions,
    importEnabled: Boolean,
) {
    var fileToImport by rememberSaveable { mutableStateOf<String?>(null) }
    val exportPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SETTINGS_FILE_MIME_TYPE)) { uri ->
            uri?.let { actions.onExport(it.toString()) }
        }
    val importPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            fileToImport = uri?.toString()
        }
    val isIdle = !state.isExporting && !state.isImporting

    Column {
        SettingsActionButton(
            text = stringResource(R.string.settings_file_export_button),
            description = stringResource(R.string.settings_file_export_description),
            onClick = { exportPicker.launch(state.suggestedFileName) },
            enabled = isIdle,
            isInProgress = state.isExporting,
        )
        SectionText(stringResource(R.string.settings_file_export_privacy))
        SettingsActionButton(
            text = stringResource(R.string.settings_file_import_button),
            description = stringResource(R.string.settings_file_import_description),
            onClick = { importPicker.launch(SettingsFileMimeTypes) },
            enabled = isIdle && importEnabled,
            isInProgress = state.isImporting,
        )
        state.success.resolveOrNull()?.let { SectionText(it) }
        state.error.resolveOrNull()?.let { message ->
            DismissibleError(
                message = message,
                onDismiss = actions.onDismissResult,
                modifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium),
            )
        }
    }

    fileToImport?.let { location ->
        ImportConfirmationDialog(
            onConfirm = {
                fileToImport = null
                actions.onImport(location)
            },
            onDismiss = { fileToImport = null },
        )
    }
}

@Composable
private fun SectionText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium),
    )
}

@Composable
private fun ImportConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_file_import_confirm_title)) },
        text = { Text(stringResource(R.string.settings_file_import_confirm_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.settings_file_import_confirm_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        },
    )
}
