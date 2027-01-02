package app.readylytics.health.ui.recovery

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import app.readylytics.health.R
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.NeutralCard

/**
 * Premium recovery screen displayed when the database encryption key is lost or corrupted.
 * Prevents silent data deletion by prompting the user to either restore from a backup or
 * reset the database completely.
 */
@Composable
fun DatabaseRecoveryScreen(
    state: DatabaseRecoveryUiState,
    onReset: () -> Unit,
    onRestore: (backup: Uri, password: String?) -> Unit,
    onCancelPassword: () -> Unit,
    onRestartApp: () -> Unit,
) {
    var isConfirmingReset by rememberSaveable { mutableStateOf(false) }
    val filePickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { onRestore(it, null) }
        }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(MaterialTheme.spacing.pageSectionGapLarge)
                    .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            RecoveryHeader()
            Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))
            RecoveryOutcome(state)
            when (state) {
                DatabaseRecoveryUiState.Working -> WorkingIndicator()
                is DatabaseRecoveryUiState.RestartRequired -> RestartButton(onRestartApp)
                else ->
                    RecoveryActions(
                        onRestore = { filePickerLauncher.launch("application/zip") },
                        onReset = { isConfirmingReset = true },
                        onTryAgain = onRestartApp,
                    )
            }
        }
    }

    if (isConfirmingReset) {
        ResetConfirmationDialog(
            onConfirm = {
                isConfirmingReset = false
                onReset()
            },
            onDismiss = { isConfirmingReset = false },
        )
    }
    if (state is DatabaseRecoveryUiState.NeedsPassword) {
        BackupPasswordDialog(
            previousWasWrong = state.previousWasWrong,
            onConfirm = { onRestore(state.backup, it) },
            onDismiss = onCancelPassword,
        )
    }
}

@Composable
private fun RecoveryOutcome(state: DatabaseRecoveryUiState) {
    val colors = MaterialTheme.colorScheme
    when (state) {
        DatabaseRecoveryUiState.RestoreFailed ->
            RecoveryMessage(
                stringResource(R.string.recovery_error_default),
                colors.errorContainer,
                colors.onErrorContainer,
            )
        DatabaseRecoveryUiState.ResetFailed ->
            RecoveryMessage(
                stringResource(R.string.recovery_reset_error),
                colors.errorContainer,
                colors.onErrorContainer,
            )
        is DatabaseRecoveryUiState.RestartRequired ->
            RecoveryMessage(
                stringResource(if (state.restored) R.string.recovery_success else R.string.recovery_reset_success),
                colors.primaryContainer,
                colors.onPrimaryContainer,
            )
        else -> Unit
    }
}

@Composable
private fun RecoveryHeader() {
    Icon(
        imageVector = Icons.Default.Warning,
        contentDescription = stringResource(R.string.accessibility_security_alert),
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(bottom = MaterialTheme.spacing.pageSectionGap),
    )
    Text(
        text = stringResource(R.string.recovery_title),
        style = MaterialTheme.typography.headlineMediumEmphasized,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(MaterialTheme.spacing.small))
    Text(
        text = stringResource(R.string.recovery_description),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun RecoveryMessage(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.largeIncreased,
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.fillMaxWidth().padding(bottom = MaterialTheme.spacing.pageSectionGap),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(MaterialTheme.spacing.medium),
        )
    }
}

@Composable
private fun WorkingIndicator() {
    CircularProgressIndicator(modifier = Modifier.padding(MaterialTheme.spacing.pageSectionGap))
    Text(
        text = stringResource(R.string.recovery_working_message),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun RestartButton(onRestartApp: () -> Unit) {
    Button(onClick = onRestartApp, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.recovery_restart_button))
    }
}

@Composable
private fun RecoveryActions(
    onRestore: () -> Unit,
    onReset: () -> Unit,
    onTryAgain: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    TextButton(onClick = onTryAgain, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.recovery_try_again_button))
    }
    Spacer(Modifier.height(MaterialTheme.spacing.small))
    RecoveryCard(
        title = stringResource(R.string.recovery_recommended_title),
        body = stringResource(R.string.recovery_recommended_body),
        titleColor = colors.primary,
    ) {
        Button(onClick = onRestore, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.recovery_restore_button))
        }
    }
    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
    RecoveryCard(
        title = stringResource(R.string.recovery_danger_title),
        body = stringResource(R.string.recovery_danger_body),
        titleColor = colors.error,
    ) {
        OutlinedButton(
            onClick = onReset,
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.recovery_reset_button))
        }
    }
}

/** One way out of the locked database: what it does, and the button that does it. */
@Composable
private fun RecoveryCard(
    title: String,
    body: String,
    titleColor: Color,
    action: @Composable () -> Unit,
) {
    NeutralCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(MaterialTheme.spacing.large),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMediumEmphasized, color = titleColor)
            Spacer(Modifier.height(MaterialTheme.spacing.small))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
            action()
        }
    }
}
