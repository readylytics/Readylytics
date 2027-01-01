package app.readylytics.health.ui.recovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.readylytics.health.R
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.PasswordField
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
internal fun ResetConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.recovery_reset_confirm_title)) },
        text = { Text(stringResource(R.string.recovery_reset_confirm_body)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.recovery_reset_confirm_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        },
    )
}

/** The saved backup password may be unreadable for the same reason as the database key. */
@Composable
internal fun BackupPasswordDialog(
    previousWasWrong: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var isVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.recovery_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                Text(
                    stringResource(
                        if (previousWasWrong) R.string.recovery_password_wrong else R.string.recovery_password_body,
                    ),
                )
                PasswordField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.recovery_password_label),
                    isVisible = isVisible,
                    onVisibilityToggle = { isVisible = !isVisible },
                    isError = previousWasWrong,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(password) },
                shapes = ButtonDefaults.shapes(),
                enabled = password.isNotBlank(),
            ) {
                Text(stringResource(R.string.recovery_password_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        },
    )
}
