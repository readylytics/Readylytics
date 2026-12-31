package app.readylytics.health.feature.settings.physiologyprofile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.SettingsToggleItem
import app.readylytics.health.core.ui.components.settings.BirthdayDatePickerField
import app.readylytics.health.core.ui.settings.HeightInputField
import app.readylytics.health.feature.settings.HeartRateZonesState
import app.readylytics.health.feature.settings.PhysiologySettingsState
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsEvent
import app.readylytics.health.feature.settings.common.resyncGateEnabled
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun HeartRateZoneSection(
    uiState: HeartRateZonesState,
    physiologyState: PhysiologySettingsState,
    onEvent: (SettingsEvent) -> Unit,
    onPhysiologyEvent: (SettingsEvent) -> Unit,
    isResyncing: Boolean = false,
) {
    val controlsEnabled = resyncGateEnabled(isResyncing)
    val fieldModifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium)

    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        SettingsToggleItem(
            label = stringResource(R.string.hr_auto_calculate_label),
            description = stringResource(R.string.hr_auto_calculate_desc),
            checked = uiState.autoCalculateMaxHr,
            onCheckedChange = { onEvent(SettingsEvent.AutoCalculateMaxHrChanged(it)) },
            enabled = controlsEnabled,
        )
        AnimatedVisibility(visible = uiState.autoCalculateMaxHr, modifier = fieldModifier) {
            PersonalDataFields(state = physiologyState, onEvent = onPhysiologyEvent, enabled = controlsEnabled)
        }
        MaxHeartRateField(uiState = uiState, onEvent = onEvent, enabled = controlsEnabled, modifier = fieldModifier)
        SettingsToggleItem(
            label = stringResource(R.string.hr_manual_zone_editing_label),
            description = stringResource(R.string.hr_manual_zone_editing_desc),
            checked = uiState.manualZoneEditing,
            onCheckedChange = { onEvent(SettingsEvent.ManualZoneEditingChanged(it)) },
            enabled = controlsEnabled,
        )
        Column(modifier = fieldModifier, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            if (uiState.manualZoneEditing) {
                ZoneEditingSection(uiState = uiState, onEvent = onEvent, enabled = controlsEnabled)
            } else {
                CalculatedZones(uiState)
            }
            Text(
                stringResource(CoreUiR.string.hr_zones_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PersonalDataFields(
    state: PhysiologySettingsState,
    onEvent: (SettingsEvent) -> Unit,
    enabled: Boolean,
) {
    var isDatePickerVisible by rememberSaveable { mutableStateOf(false) }
    var isGenderMenuExpanded by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        BirthdayDatePickerField(
            birthDate = state.birthDate,
            bounds = state.birthdayBounds,
            onFieldClick = { isDatePickerVisible = true },
            onDateSelected = { onEvent(SettingsEvent.BirthdayChanged(it)) },
            showDialog = isDatePickerVisible,
            onDialogDismiss = { isDatePickerVisible = false },
            enabled = enabled,
        )
        Text(
            stringResource(R.string.hr_age_display, state.age),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GenderSelector(
            selectedGender = state.gender,
            expanded = isGenderMenuExpanded,
            onExpandedChange = { isGenderMenuExpanded = it },
            onGenderSelected = { onEvent(SettingsEvent.GenderChanged(it)) },
            enabled = enabled,
        )
        HeightInputField(
            heightCm = state.heightCm,
            onHeightChange = { onEvent(SettingsEvent.HeightChanged(it)) },
            unitSystem = state.unitSystem,
        )
    }
}

@Composable
private fun MaxHeartRateField(
    uiState: HeartRateZonesState,
    onEvent: (SettingsEvent) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable(uiState.maxHeartRate) { mutableStateOf(uiState.maxHeartRate.toString()) }
    val hintRes = if (uiState.autoCalculateMaxHr) R.string.hr_calculated_from_age else R.string.hr_manual_override
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onEvent(SettingsEvent.MaxHeartRateChanged(it))
        },
        label = { Text(stringResource(R.string.hr_max_rate_label)) },
        enabled = !uiState.autoCalculateMaxHr && enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        supportingText = { Text(stringResource(hintRes)) },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun CalculatedZones(uiState: HeartRateZonesState) {
    val limits =
        with(uiState) {
            listOf(zone1MinPercent, zone1MaxPercent, zone2MaxPercent, zone3MaxPercent, zone4MaxPercent, 1f)
        }.map { (uiState.maxHeartRate * it.toDouble()).roundToInt() }

    Text(
        stringResource(R.string.hr_calculated_zones_header),
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
    )
    limits.zipWithNext().forEachIndexed { index, (lower, upper) ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(CoreUiR.string.hr_zone_n, index + 1), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = stringResource(R.string.hr_zone_range_display, lower, upper),
                style = MaterialTheme.typography.bodyMediumEmphasized,
            )
        }
    }
}
