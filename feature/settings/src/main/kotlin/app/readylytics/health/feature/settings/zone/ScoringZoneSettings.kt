package app.readylytics.health.feature.settings.zone

import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.feature.settings.R
import java.time.Instant
import java.time.ZoneId

/** Shows the zone the days are cut in and lets the user change it. */
@Composable
fun ScoringZoneSettingsSection(viewModel: ScoringZoneViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // The one place that needs the device's zone: to offer it and to point out a difference.
    val deviceZone = remember { ZoneId.systemDefault() }
    ScoringZoneSettings(uiState, deviceZone, viewModel::changeZone)
}

@Composable
internal fun ScoringZoneSettings(
    uiState: ScoringZoneUiState,
    deviceZone: ZoneId,
    onZoneChange: (ZoneId) -> Unit,
) {
    val zone = uiState.zone ?: return
    var isPickerOpen by rememberSaveable { mutableStateOf(false) }

    ListItem(
        headlineContent = { Text(stringResource(R.string.scoring_zone_title)) },
        supportingContent = { ScoringZoneDescription(zone, deviceZone, uiState) },
        modifier = Modifier.clickable(enabled = !uiState.isBusy) { isPickerOpen = true },
    )

    if (isPickerOpen) {
        ScoringZonePickerDialog(
            current = zone,
            deviceZone = deviceZone,
            onConfirm = {
                isPickerOpen = false
                onZoneChange(it)
            },
            onDismiss = { isPickerOpen = false },
        )
    }
}

@Composable
private fun ScoringZoneDescription(
    zone: ZoneId,
    deviceZone: ZoneId,
    uiState: ScoringZoneUiState,
) {
    val current = stringResource(R.string.scoring_zone_value, zone.displayName(), zone.offsetName(Instant.now()))
    val note =
        when {
            uiState.hasFailed -> stringResource(R.string.scoring_zone_change_failed)
            uiState.isBusy -> stringResource(R.string.scoring_zone_busy)
            zone != deviceZone -> stringResource(R.string.scoring_zone_differs, deviceZone.displayName())
            else -> stringResource(R.string.scoring_zone_description)
        }
    Text(
        text = "$current\n$note",
        color = if (uiState.hasFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
