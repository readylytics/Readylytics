package app.readylytics.health.feature.onboarding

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.documentfile.provider.DocumentFile
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.DismissibleError
import app.readylytics.health.core.ui.components.PasswordField
import app.readylytics.health.core.ui.components.ProgressButton
import app.readylytics.health.feature.onboarding.R
import app.readylytics.health.core.ui.R as CoreR

@Composable
fun RestoreBackupScreen(
    state: OnboardingRestoreState,
    onRestoreClick: (uri: Uri, password: String) -> Unit,
    onDismissError: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var selectedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    val filePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                selectedUri = uri
                selectedFileName = DocumentFile.fromSingleUri(context, uri)?.name
            }
        }

    val isBusy = state.isValidating || state.isRestoring
    val resolvedError = state.error.resolveOrNull()

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(MaterialTheme.spacing.pageSectionGapLarge)
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
    ) {
        RestoreHeader(onBack = onBack, isBusy = isBusy)
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))
        RestoreFileSection(
            selectedFileName = selectedFileName,
            isBusy = isBusy,
            filePickerLauncher = filePickerLauncher,
        )
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
        RestorePasswordField(
            password = password,
            onPasswordChange = { password = it },
            showPassword = showPassword,
            onShowPasswordToggle = { showPassword = !showPassword },
            isBusy = isBusy,
            selectedUri = selectedUri,
            onRestoreClick = onRestoreClick,
        )
        resolvedError?.let { message ->
            Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
            DismissibleError(message = message, onDismiss = onDismissError)
        }
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))
        RestoreSubmitButton(
            selectedUri = selectedUri,
            password = password,
            isBusy = isBusy,
            onRestoreClick = onRestoreClick,
        )
    }
}

@Composable
private fun RestoreFileSection(
    selectedFileName: String?,
    isBusy: Boolean,
    filePickerLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>,
) {
    FilledTonalButton(
        onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
        shapes = ButtonDefaults.shapes(),
        enabled = !isBusy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Filled.Description, contentDescription = null)
        Spacer(Modifier.width(MaterialTheme.spacing.pageSectionGapSmall))
        Text(selectedFileName ?: stringResource(R.string.onboarding_restore_select_file_button))
    }
}

@Composable
private fun RestoreHeader(
    onBack: () -> Unit,
    isBusy: Boolean,
) {
    IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), enabled = !isBusy) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(CoreR.string.back))
    }
    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
    Text(
        text = stringResource(R.string.onboarding_restore_title),
        style = MaterialTheme.typography.headlineSmallEmphasized,
    )
    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
    Text(
        text = stringResource(R.string.onboarding_restore_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RestoreSubmitButton(
    selectedUri: Uri?,
    password: String,
    isBusy: Boolean,
    onRestoreClick: (uri: Uri, password: String) -> Unit,
) {
    ProgressButton(
        text = stringResource(R.string.onboarding_restore_button),
        onClick = { selectedUri?.let { onRestoreClick(it, password) } },
        enabled = selectedUri != null && password.isNotEmpty() && !isBusy,
        isInProgress = isBusy,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RestorePasswordField(
    password: String,
    onPasswordChange: (String) -> Unit,
    showPassword: Boolean,
    onShowPasswordToggle: () -> Unit,
    isBusy: Boolean,
    selectedUri: Uri?,
    onRestoreClick: (uri: Uri, password: String) -> Unit,
) {
    PasswordField(
        value = password,
        onValueChange = onPasswordChange,
        label = stringResource(R.string.onboarding_restore_password_label),
        isVisible = showPassword,
        onVisibilityToggle = onShowPasswordToggle,
        enabled = !isBusy,
        onDone = {
            selectedUri?.takeIf { password.isNotEmpty() && !isBusy }?.let { onRestoreClick(it, password) }
        },
    )
}
