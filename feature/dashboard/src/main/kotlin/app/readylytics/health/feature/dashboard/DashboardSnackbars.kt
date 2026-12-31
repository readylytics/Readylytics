package app.readylytics.health.feature.dashboard

import android.content.ClipData
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.UiText
import app.readylytics.health.core.ui.common.resolveOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun DashboardSnackbarHost(
    hostState: SnackbarHostState,
    isManagingCards: Boolean,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier =
            modifier
                .then(buildSnackbarPaddingModifier(isManagingCards)),
        snackbar = { data ->
            val isError = (data.visuals as? ColoredSnackbarVisuals)?.isError == true
            Snackbar(
                data,
                containerColor =
                    if (isError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.inverseSurface
                    },
                contentColor =
                    if (isError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.inverseOnSurface
                    },
            )
        },
    )
}

@Composable
private fun buildSnackbarPaddingModifier(isManagingCards: Boolean): Modifier =
    Modifier.padding(
        start = MaterialTheme.spacing.pageHorizontal,
        end = MaterialTheme.spacing.pageHorizontal,
        top = MaterialTheme.spacing.pageSectionGap,
        // 88.dp: no grid token, clears the edit-mode toolbar
        bottom = if (isManagingCards) 88.dp else MaterialTheme.spacing.pageBottom,
    )

@Composable
internal fun DashboardSnackbarEffects(
    viewModel: DashboardViewModel,
    snackbarHostState: SnackbarHostState,
    clipboardManager: Clipboard,
    copiedMessage: String,
    clipLabel: String,
    loadError: UiText?,
) {
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val resolvedError = errorMessage.resolveOrNull()
    val resolvedLoadError = loadError.resolveOrNull()
    val dailyPromptText by viewModel.dailyPromptText.collectAsStateWithLifecycle()

    LaunchedEffect(errorMessage) {
        if (resolvedError != null) {
            snackbarHostState.showSnackbar(ColoredSnackbarVisuals(resolvedError, isError = true))
        }
    }

    // Keyed on the UiText value, so a repeated identical load error shows once, not per emission.
    LaunchedEffect(loadError) {
        if (resolvedLoadError != null) {
            snackbarHostState.showSnackbar(ColoredSnackbarVisuals(resolvedLoadError, isError = true))
        }
    }

    LaunchedEffect(dailyPromptText) {
        dailyPromptText?.let { prompt ->
            clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabel, prompt.text)))
            snackbarHostState.showSnackbar(ColoredSnackbarVisuals(copiedMessage, isError = false))
            viewModel.clearDailyPromptText()
        }
    }
}

internal fun copySetupPromptAndNotify(
    scope: CoroutineScope,
    clipboardManager: Clipboard,
    clipLabel: String,
    setupPrompt: String,
    copiedMessage: String,
    snackbarHostState: SnackbarHostState,
) {
    scope.launch {
        clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabel, setupPrompt)))
        snackbarHostState.showSnackbar(ColoredSnackbarVisuals(copiedMessage, isError = false))
    }
}
