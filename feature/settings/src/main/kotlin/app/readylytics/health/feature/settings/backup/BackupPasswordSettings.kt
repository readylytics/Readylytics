package app.readylytics.health.feature.settings.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.input.ImeAction
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.PasswordField
import app.readylytics.health.feature.settings.LocalBackupState
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsEvent
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
internal fun BackupPasswordSection(
    uiState: LocalBackupState,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        Text(
            text = stringResource(R.string.backup_security_section),
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
        )
        PasswordStatusRow(
            isPasswordSet = uiState.isPasswordSet,
            onChange = { onEvent(SettingsEvent.OpenSetPasswordDialog) },
        )
        PasswordCheck(verificationResult = uiState.passwordVerificationResult, onEvent = onEvent)
    }
}

@Composable
private fun PasswordStatusRow(
    isPasswordSet: Boolean,
    onChange: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.backup_password_label), style = MaterialTheme.typography.bodyLarge)
            Text(
                text =
                    stringResource(
                        if (isPasswordSet) R.string.backup_encryption_enabled else R.string.backup_encryption_disabled,
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onChange, shapes = ButtonDefaults.shapes()) {
            Text(stringResource(if (isPasswordSet) R.string.action_change else R.string.action_set))
        }
    }
}

@Composable
private fun PasswordCheck(
    verificationResult: Boolean?,
    onEvent: (SettingsEvent) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var isVisible by remember { mutableStateOf(false) }

    PasswordField(
        value = password,
        onValueChange = {
            password = it
            onEvent(SettingsEvent.ClearPasswordVerificationResult)
        },
        label = stringResource(R.string.backup_test_password_label),
        isVisible = isVisible,
        onVisibilityToggle = { isVisible = !isVisible },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) {
            verificationResult?.let { isMatch -> VerificationResult(isMatch) }
        }
        TextButton(
            onClick = { onEvent(SettingsEvent.VerifyBackupPassword(password)) },
            shapes = ButtonDefaults.shapes(),
            enabled = password.isNotEmpty(),
        ) {
            Text(stringResource(R.string.action_verify))
        }
    }
}

@Composable
private fun VerificationResult(isMatch: Boolean) {
    Text(
        text = stringResource(if (isMatch) R.string.backup_password_match else R.string.backup_password_no_match),
        style = MaterialTheme.typography.bodySmall,
        color = if (isMatch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

@Composable
internal fun SetPasswordDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var repeatPassword by remember { mutableStateOf("") }
    val isMatch = password == repeatPassword

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_set_password_title)) },
        text = {
            NewPasswordFields(
                password = password,
                onPasswordChange = { password = it },
                repeatPassword = repeatPassword,
                onRepeatPasswordChange = { repeatPassword = it },
                hasMismatch = !isMatch && repeatPassword.isNotEmpty(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password) },
                shapes = ButtonDefaults.shapes(),
                enabled = password.isNotEmpty() && isMatch,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        },
    )
}

@Composable
private fun NewPasswordFields(
    password: String,
    onPasswordChange: (String) -> Unit,
    repeatPassword: String,
    onRepeatPasswordChange: (String) -> Unit,
    hasMismatch: Boolean,
) {
    var isVisible by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        Text(
            stringResource(R.string.dialog_set_password_body),
            style = MaterialTheme.typography.bodySmall,
        )
        PasswordField(
            value = password,
            onValueChange = onPasswordChange,
            label = stringResource(R.string.backup_new_password_label),
            isVisible = isVisible,
            onVisibilityToggle = { isVisible = !isVisible },
            imeAction = ImeAction.Next,
        )
        PasswordField(
            value = repeatPassword,
            onValueChange = onRepeatPasswordChange,
            label = stringResource(R.string.backup_repeat_password_label),
            isVisible = isVisible,
            isError = hasMismatch,
        )
        if (hasMismatch) {
            Text(
                text = stringResource(R.string.error_passwords_do_not_match),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
