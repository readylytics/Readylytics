package app.readylytics.health.feature.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.SettingsFileMimeTypes
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.DismissibleError
import app.readylytics.health.feature.onboarding.R

private val WELCOME_ICON_SIZE = 56.dp

@Composable
internal fun WelcomeScreen(
    onNext: () -> Unit,
    settingsImport: OnboardingImport,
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
        WelcomeIcon()
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))
        WelcomeTitle()
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
        WelcomeSubtitle()
        Spacer(Modifier.height(MaterialTheme.spacing.extraLarge))
        WelcomeFeatureHighlights()
        Spacer(Modifier.height(MaterialTheme.spacing.extraLarge))
        WelcomePrivacyNote()
        Spacer(Modifier.height(MaterialTheme.spacing.extraLarge))
        WelcomeActionButtons(onNext = onNext, settingsImport = settingsImport)
    }
}

@Composable
private fun WelcomeIcon() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Icon(
            imageVector = Icons.Filled.Favorite,
            contentDescription = null,
            modifier = Modifier.padding(MaterialTheme.spacing.large).size(WELCOME_ICON_SIZE),
        )
    }
}

@Composable
private fun WelcomeTitle() {
    Text(
        text = stringResource(R.string.onboarding_welcome_title),
        style = MaterialTheme.typography.headlineMediumEmphasized,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun WelcomeSubtitle() {
    Text(
        text = stringResource(R.string.onboarding_welcome_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WelcomePrivacyNote() {
    Text(
        text = stringResource(R.string.onboarding_privacy_note),
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WelcomeActionButtons(
    onNext: () -> Unit,
    settingsImport: OnboardingImport,
) {
    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { settingsImport.onFileSelected(it.toString()) }
        }
    Button(
        onClick = onNext,
        shapes = ButtonDefaults.shapes(),
        enabled = !settingsImport.state.isImporting,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.onboarding_get_started))
    }

    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))

    TextButton(
        onClick = { filePicker.launch(SettingsFileMimeTypes) },
        shapes = ButtonDefaults.shapes(),
        enabled = !settingsImport.state.isImporting,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.onboarding_import_settings_button))
    }
    settingsImport.state.error.resolveOrNull()?.let { message ->
        DismissibleError(message = message, onDismiss = settingsImport.onDismissError)
    }
}

@Composable
private fun WelcomeFeatureHighlights() {
    val features = WelcomeFeature.entries
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        features.forEachIndexed { index, feature ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = index, count = features.size),
                leadingContent = {
                    Icon(feature.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
                supportingContent = { Text(stringResource(feature.descriptionRes)) },
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.cardContainer),
            ) {
                Text(stringResource(feature.titleRes))
            }
        }
    }
}

private enum class WelcomeFeature(
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
) {
    SLEEP(
        Icons.Filled.Favorite,
        R.string.onboarding_feature_sleep_title,
        R.string.onboarding_feature_sleep_desc,
    ),
    HRV(
        Icons.Filled.FavoriteBorder,
        R.string.onboarding_feature_hrv_title,
        R.string.onboarding_feature_hrv_desc,
    ),
    TRAINING(
        Icons.Filled.Notifications,
        R.string.onboarding_feature_training_title,
        R.string.onboarding_feature_training_desc,
    ),
}
