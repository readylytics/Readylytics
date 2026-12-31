package app.readylytics.health.feature.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.settings.RetentionSlider

@Composable
fun RetentionSetupScreen(
    onContinueClick: (retentionDays: Int) -> Unit,
    onOpenSettingsClick: () -> Unit,
    requiredPermissions: Set<String>,
    optionalPermissions: Set<String>,
    modifier: Modifier = Modifier,
) {
    var retentionDays by remember { mutableIntStateOf(SettingsDefaults.RETENTION_DAYS) }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(MaterialTheme.spacing.pageSectionGapLarge),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
        ) {
            RetentionHeaderSection()
            Spacer(Modifier.height(MaterialTheme.spacing.large))
            RetentionSliderSection(
                retentionDays = retentionDays,
                onRetentionDaysChanged = { retentionDays = it },
            )
            Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))
            PermissionsSummary(
                requiredPermissions = requiredPermissions,
                optionalPermissions = optionalPermissions,
            )
        }

        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
        RetentionActionButtons(
            retentionDays = retentionDays,
            onContinueClick = onContinueClick,
            onOpenSettingsClick = onOpenSettingsClick,
        )
    }
}

@Composable
private fun RetentionHeaderSection() {
    Text(
        text = stringResource(R.string.onboarding_retention_title),
        style = MaterialTheme.typography.headlineSmallEmphasized,
        modifier = Modifier.fillMaxWidth(),
    )

    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))

    Text(
        text = stringResource(R.string.onboarding_retention_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RetentionSliderSection(
    retentionDays: Int,
    onRetentionDaysChanged: (Int) -> Unit,
) {
    RetentionSlider(
        enabled = true,
        retentionDays = retentionDays,
        onEnabledChanged = {},
        onRetentionDaysChanged = onRetentionDaysChanged,
        showEnableToggle = false,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RetentionActionButtons(
    retentionDays: Int,
    onContinueClick: (retentionDays: Int) -> Unit,
    onOpenSettingsClick: () -> Unit,
) {
    Button(
        onClick = { onContinueClick(retentionDays) },
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.onboarding_grant_access))
    }

    Spacer(Modifier.height(MaterialTheme.spacing.small))

    TextButton(
        onClick = onOpenSettingsClick,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.onboarding_open_hc_settings))
    }
}

@Composable
private fun PermissionsSummary(
    requiredPermissions: Set<String>,
    optionalPermissions: Set<String>,
) {
    Text(
        text = stringResource(R.string.onboarding_hc_permissions_label),
        style = MaterialTheme.typography.titleMediumEmphasized,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(MaterialTheme.spacing.extraSmall))
    Text(
        text = stringResource(R.string.onboarding_hc_permissions_desc),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )

    Spacer(Modifier.height(MaterialTheme.spacing.smallMedium))

    NeutralCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(MaterialTheme.spacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.smallMedium),
        ) {
            PermissionGroup(R.string.onboarding_required_permissions_label, requiredPermissions)
            if (optionalPermissions.isNotEmpty()) {
                PermissionGroup(R.string.onboarding_optional_permissions_label, optionalPermissions)
            }
        }
    }
}

@Composable
private fun PermissionGroup(
    @StringRes titleRes: Int,
    permissions: Set<String>,
) {
    Column {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(MaterialTheme.spacing.extraSmall))
        permissions.mapNotNull { healthPermissionLabelRes(it) }.forEach { labelRes ->
            PermissionBulletRow(stringResource(labelRes))
        }
    }
}
