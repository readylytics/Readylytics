package app.readylytics.health.feature.settings.backup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.backup.BackupFileInfo
import app.readylytics.health.feature.settings.LocalBackupState
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsEvent
import java.text.DateFormat
import java.util.Date

@Composable
internal fun AvailableBackups(
    uiState: LocalBackupState,
    enabled: Boolean,
    onEvent: (SettingsEvent) -> Unit,
) {
    val rowModifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium)
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall)) {
        Text(
            text = stringResource(R.string.backup_section_available),
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
            modifier = rowModifier,
        )
        when {
            uiState.isLoadingBackups -> BackupProgressMessage(R.string.backup_loading_message, rowModifier)
            uiState.availableBackups.isEmpty() ->
                Text(
                    text = stringResource(R.string.backup_none_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = rowModifier,
                )
            else ->
                uiState.availableBackups.forEach { file ->
                    BackupFileItem(
                        file = file,
                        onRestore = { onEvent(SettingsEvent.RestoreLocalBackup(file)) },
                        onDelete = { onEvent(SettingsEvent.DeleteLocalBackup(file)) },
                        enabled = enabled,
                    )
                }
        }
    }
}

/** Small spinner with a message, for backup work that has no button of its own. */
@Composable
internal fun BackupProgressMessage(
    @StringRes messageRes: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        modifier = modifier.padding(vertical = MaterialTheme.spacing.small),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(MaterialTheme.dimens.iconSmall),
            strokeWidth = MaterialTheme.dimens.progressStrokeWidth,
        )
        Text(text = stringResource(messageRes), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BackupFileItem(
    file: BackupFileInfo,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean,
) {
    val backupDate =
        DateFormat
            .getDateTimeInstance(
                DateFormat.MEDIUM,
                DateFormat.SHORT,
            ).format(Date(file.lastModified))

    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                modifier = Modifier.size(MaterialTheme.dimens.iconStandard),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        supportingContent = {
            Text(
                text = stringResource(R.string.backup_size_kb, file.sizeBytes / 1024),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRestore, shapes = ButtonDefaults.shapes(), enabled = enabled) {
                    Text(stringResource(R.string.action_restore))
                }
                IconButton(
                    onClick = onDelete,
                    shapes = IconButtonDefaults.shapes(),
                    enabled = enabled,
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.accessibility_backup_delete, backupDate),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
    ) {
        Text(
            text = backupDate,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
