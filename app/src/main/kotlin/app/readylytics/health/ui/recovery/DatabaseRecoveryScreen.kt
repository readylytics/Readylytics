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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
    onResetDatabase: () -> Unit,
    onRestoreBackup: (Uri, onResult: (Boolean, String?) -> Unit) -> Unit,
) {
    var isRestoring by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var successMessage by remember { mutableStateOf<String?>(null) }

    val recoverySuccess = stringResource(R.string.recovery_success)
    val recoveryErrorDefault = stringResource(R.string.recovery_error_default)

    val filePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent(),
        ) { uri: Uri? ->
            if (uri != null) {
                isRestoring = true
                errorMessage = null
                successMessage = null
                onRestoreBackup(uri) { success, errorMsg ->
                    isRestoring = false
                    if (success) {
                        successMessage = recoverySuccess
                    } else {
                        errorMessage = errorMsg ?: recoveryErrorDefault
                    }
                }
            }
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

            val colors = MaterialTheme.colorScheme
            errorMessage?.let { RecoveryMessage(it, colors.errorContainer, colors.onErrorContainer) }
            successMessage?.let { RecoveryMessage(it, colors.primaryContainer, colors.onPrimaryContainer) }

            if (isRestoring) {
                RestoringIndicator()
            } else {
                RecoveryActions(
                    onRestore = { filePickerLauncher.launch("application/zip") },
                    onReset = onResetDatabase,
                )
            }
        }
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

/** Outcome of the last restore attempt. */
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
private fun RestoringIndicator() {
    CircularProgressIndicator(modifier = Modifier.padding(MaterialTheme.spacing.pageSectionGap))
    Text(
        text = stringResource(R.string.recovery_restoring_message),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun RecoveryActions(
    onRestore: () -> Unit,
    onReset: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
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
