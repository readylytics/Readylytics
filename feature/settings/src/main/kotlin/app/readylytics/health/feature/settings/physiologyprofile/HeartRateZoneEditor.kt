package app.readylytics.health.feature.settings.physiologyprofile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.validation.HeartRateConstants
import app.readylytics.health.feature.settings.HeartRateZonesState
import app.readylytics.health.feature.settings.R
import app.readylytics.health.feature.settings.SettingsEvent
import app.readylytics.health.core.ui.R as CoreUiR

private val ZONE_LABEL_WIDTH = 60.dp
private val ZONE_FIELD_WIDTH = 72.dp

/** Number of heart-rate zones; the upper limit of the last one is always the maximum heart rate. */
private const val ZONE_COUNT = 5

/** Editable limits: the lower limit of zone 1, then the upper limits of zones 1 to 4. */
@Composable
internal fun ZoneEditingSection(
    uiState: HeartRateZonesState,
    onEvent: (SettingsEvent) -> Unit,
    enabled: Boolean = true,
) {
    var bounds by rememberSaveable { mutableStateOf(uiState.zoneBounds().map(Int::toString)) }
    val maxHr = uiState.maxHeartRate

    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        Text(
            stringResource(R.string.hr_zones_section_title),
            style = MaterialTheme.typography.labelLargeEmphasized,
            color = MaterialTheme.colorScheme.primary,
        )
        for (zone in 1..ZONE_COUNT) {
            ZoneRow(
                label = stringResource(CoreUiR.string.hr_zone_n, zone),
                minValue = bounds[zone - 1],
                maxValue = bounds.getOrNull(zone) ?: maxHr.toString(),
                enabled = enabled,
                onMinChange = { value: String -> bounds = bounds.replaceAt(0, value) }.takeIf { zone == 1 },
                onMaxChange = { value: String -> bounds = bounds.replaceAt(zone, value) }.takeIf { zone < ZONE_COUNT },
            )
        }

        val validBounds = remember(bounds, maxHr) { parseZoneBounds(bounds, maxHr) }
        if (validBounds != null) {
            Button(
                onClick = { onEvent(validBounds.toZoneBpmsChanged()) },
                shapes = ButtonDefaults.shapes(),
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.hr_save_zones_button))
            }
        } else {
            Text(
                stringResource(R.string.error_hr_zones_invalid, maxHr),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun HeartRateZonesState.zoneBounds(): List<Int> =
    listOf(zone1MinBpm, zone1MaxBpm, zone2MaxBpm, zone3MaxBpm, zone4MaxBpm)

private fun List<String>.replaceAt(
    index: Int,
    value: String,
): List<String> = mapIndexed { i, current -> if (i == index) value else current }

/** Returns the limits as numbers, or null unless they rise strictly within 1 and [maxHr]. */
internal fun parseZoneBounds(
    bounds: List<String>,
    maxHr: Int,
): List<Int>? {
    val values = bounds.mapNotNull(String::toIntOrNull)
    val isComplete = values.size == bounds.size
    return values.takeIf {
        isComplete && it.all { bpm -> bpm in 1..maxHr } && it.zipWithNext().all { (lower, upper) -> lower < upper }
    }
}

private fun List<Int>.toZoneBpmsChanged(): SettingsEvent =
    SettingsEvent.ZoneBpmsChanged(this[0], this[1], this[2], this[3], this[4])

/** One zone. A limit without a change callback is shown but cannot be edited. */
@Composable
private fun ZoneRow(
    label: String,
    minValue: String,
    maxValue: String,
    enabled: Boolean,
    onMinChange: ((String) -> Unit)?,
    onMaxChange: ((String) -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Text(
            label,
            modifier = Modifier.width(ZONE_LABEL_WIDTH),
            style = MaterialTheme.typography.labelLarge,
        )
        ZoneField(value = minValue, onValueChange = onMinChange, enabled = enabled)
        Text("–", style = MaterialTheme.typography.bodySmall)
        ZoneField(value = maxValue, onValueChange = onMaxChange, enabled = enabled)
    }
}

@Composable
private fun ZoneField(
    value: String,
    onValueChange: ((String) -> Unit)?,
    enabled: Boolean,
) {
    val isValid =
        value.toIntOrNull()?.let {
            it in HeartRateConstants.MIN_HEART_RATE..HeartRateConstants.MAX_HEART_RATE
        }
    CompactOutlinedTextField(
        value = value,
        onValueChange = { onValueChange?.invoke(it) },
        modifier = Modifier.width(ZONE_FIELD_WIDTH),
        isError = value.isNotEmpty() && isValid != true,
        enabled = onValueChange != null && enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

@Composable
private fun CompactOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        modifier =
            modifier
                .background(
                    MaterialTheme.colorScheme.surface,
                    MaterialTheme.shapes.small,
                ).border(
                    width = MaterialTheme.dimens.borderThin,
                    color =
                        if (isError) {
                            MaterialTheme.colorScheme.error
                        } else if (!enabled) {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    shape = MaterialTheme.shapes.small,
                ).padding(horizontal = MaterialTheme.spacing.smallMedium, vertical = MaterialTheme.spacing.small),
        textStyle =
            MaterialTheme.typography.bodySmall.copy(
                color =
                    if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
            ),
        singleLine = true,
        keyboardOptions = keyboardOptions,
    )
}
