package app.readylytics.health.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.ui.components.ConnectedChoiceRow
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.common.resyncGateEnabled

@Composable
fun LoadSourcesSection(
    uiState: SleepSettingsState,
    onEvent: (SettingsEvent) -> Unit,
    isResyncing: Boolean = false,
) {
    val controlsEnabled = resyncGateEnabled(isResyncing)
    Column {
        LoadSourcePicker(
            labelRes = R.string.load_sources_strain_label,
            selectedMode = uiState.strainLoadSourceMode,
            helpRes = R.string.load_sources_strain_help,
            onModeSelected = { onEvent(SettingsEvent.StrainLoadSourceModeChanged(it)) },
            enabled = controlsEnabled,
        )

        LoadSourcePicker(
            labelRes = R.string.load_sources_ras_label,
            selectedMode = uiState.rasSourceMode,
            helpRes = R.string.load_sources_ras_help,
            onModeSelected = { onEvent(SettingsEvent.RasSourceModeChanged(it)) },
            enabled = controlsEnabled,
        )

        Text(
            text = stringResource(R.string.load_sources_required_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier.padding(
                    horizontal = MaterialTheme.spacing.pageHorizontal,
                    vertical = MaterialTheme.spacing.extraSmall,
                ),
        )
        Text(
            text = stringResource(R.string.load_sources_zone_caveat),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier.padding(
                    horizontal = MaterialTheme.spacing.pageHorizontal,
                    vertical = MaterialTheme.spacing.extraSmall,
                ),
        )
    }
}

@Composable
private fun LoadSourcePicker(
    labelRes: Int,
    selectedMode: LoadSourceMode,
    helpRes: Int,
    onModeSelected: (LoadSourceMode) -> Unit,
    enabled: Boolean = true,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    ConnectedChoiceRow(
        options = LoadSourceMode.entries,
        selected = selectedMode,
        onSelected = onModeSelected,
        label = {
            stringResource(
                when (it) {
                    LoadSourceMode.WORKOUT_ONLY -> R.string.load_source_option_workout_only
                    LoadSourceMode.EVERYDAY_HEART_RATE -> R.string.load_source_option_everyday_hr
                },
            )
        },
        enabled = enabled,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    )
    Text(
        text = stringResource(helpRes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.padding(
                horizontal = MaterialTheme.spacing.pageHorizontal,
                vertical = MaterialTheme.spacing.small,
            ),
    )
}
