package app.readylytics.health.feature.settings.zone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.feature.settings.R
import java.time.Instant
import java.time.ZoneId

private val LIST_MAX_HEIGHT = 280.dp

@Composable
internal fun ScoringZonePickerDialog(
    current: ZoneId,
    deviceZone: ZoneId,
    onConfirm: (ZoneId) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedId by rememberSaveable { mutableStateOf(current.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scoring_zone_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                Text(stringResource(R.string.scoring_zone_warning), style = MaterialTheme.typography.bodyMedium)
                ZoneList(
                    zones = remember(current, deviceZone) { selectableZones(listOf(deviceZone, current)) },
                    selectedId = selectedId,
                    onSelect = { selectedId = it.id },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(ZoneId.of(selectedId)) },
                enabled = selectedId != current.id,
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.scoring_zone_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.scoring_zone_cancel))
            }
        },
    )
}

@Composable
private fun ZoneList(
    zones: List<ZoneId>,
    selectedId: String,
    onSelect: (ZoneId) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(zones, query) { zones.matching(query) }
    val now = remember { Instant.now() }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        label = { Text(stringResource(R.string.scoring_zone_search)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    LazyColumn(modifier = Modifier.heightIn(max = LIST_MAX_HEIGHT).selectableGroup()) {
        items(matches, key = { it.id }) { zone ->
            ListItem(
                headlineContent = { Text(zone.displayName()) },
                supportingContent = { Text(zone.offsetName(now)) },
                leadingContent = { RadioButton(selected = zone.id == selectedId, onClick = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier =
                    Modifier.selectable(
                        selected = zone.id == selectedId,
                        role = Role.RadioButton,
                        onClick = { onSelect(zone) },
                    ),
            )
        }
    }
}
