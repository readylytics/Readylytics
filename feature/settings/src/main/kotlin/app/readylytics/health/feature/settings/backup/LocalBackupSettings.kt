package app.readylytics.health.feature.settings.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.data.preferences.BackupSchedule
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.DismissibleError
import app.readylytics.health.core.ui.components.DropdownPreferenceItem
import app.readylytics.health.core.ui.components.ProgressButton
import app.readylytics.health.feature.settings.LocalBackupState
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsEvent

@Composable
fun LocalBackupSection(
    uiState: LocalBackupState,
    onEvent: (SettingsEvent) -> Unit,
) {
    val resolvedBackupError = uiState.backupError.resolveOrNull()

    if (uiState.showSetPasswordDialog) {
        SetPasswordDialog(
            onDismiss = { onEvent(SettingsEvent.DismissSetPasswordDialog) },
            onConfirm = { password ->
                onEvent(
                    SettingsEvent.UpdateBackupPassword(
                        password,
                        autoStartBackup = !uiState.isPasswordSet,
                    ),
                )
            },
        )
    }

    val isIdle = !uiState.isBackingUp && !uiState.isRestoring && !uiState.isReencrypting
    val sectionModifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium)

    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.smallMedium)) {
        Text(
            text = stringResource(R.string.backup_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = sectionModifier,
        )
        BackupDirectoryItem(uiState = uiState, onEvent = onEvent)
        BackupPasswordSection(uiState = uiState, onEvent = onEvent, modifier = sectionModifier)
        ProgressButton(
            text = stringResource(R.string.backup_create_button),
            onClick = { onEvent(SettingsEvent.CreateLocalBackup) },
            enabled = isIdle,
            isInProgress = uiState.isBackingUp,
            modifier = sectionModifier.fillMaxWidth(),
        )
        if (uiState.isReencrypting) {
            BackupProgressMessage(R.string.backup_reencrypting_message, sectionModifier)
        }
        BackupScheduleItem(uiState = uiState, onEvent = onEvent)
        AvailableBackups(uiState = uiState, enabled = isIdle, onEvent = onEvent)
        resolvedBackupError?.let { message ->
            DismissibleError(
                message = message,
                onDismiss = { onEvent(SettingsEvent.DismissBackupError) },
                modifier = sectionModifier,
            )
        }
    }
}

@Composable
private fun BackupDirectoryItem(
    uiState: LocalBackupState,
    onEvent: (SettingsEvent) -> Unit,
) {
    val launcher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            uri?.let {
                onEvent(SettingsEvent.ChangeBackupDirectory(it.toString()))
            }
        }

    val displayPath =
        if (uiState.backupDirectory.isNullOrBlank()) {
            stringResource(R.string.backup_directory_default)
        } else {
            uiState.backupDirectory.toUri().path ?: uiState.backupDirectory
        }

    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        supportingContent = {
            Text(
                text = displayPath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            TextButton(onClick = { launcher.launch(null) }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_change))
            }
        },
    ) {
        Text(
            text = stringResource(R.string.backup_directory_label),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun BackupScheduleItem(
    uiState: LocalBackupState,
    onEvent: (SettingsEvent) -> Unit,
) {
    val scheduleLabels = BackupSchedule.entries.associateWith { stringResource(it.labelRes()) }
    DropdownPreferenceItem(
        label = stringResource(R.string.backup_auto_label),
        selectedDisplayValue = stringResource(uiState.backupSchedule.labelRes()),
        options = BackupSchedule.entries,
        onOptionSelected = { onEvent(SettingsEvent.BackupScheduleChanged(it)) },
        optionLabel = { scheduleLabels[it] ?: it.name },
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.spacing.medium),
    )
}

@StringRes
private fun BackupSchedule.labelRes(): Int =
    when (this) {
        BackupSchedule.MANUAL -> R.string.backup_schedule_manual
        BackupSchedule.DAILY -> R.string.backup_schedule_daily
        BackupSchedule.WEEKLY -> R.string.backup_schedule_weekly
    }
