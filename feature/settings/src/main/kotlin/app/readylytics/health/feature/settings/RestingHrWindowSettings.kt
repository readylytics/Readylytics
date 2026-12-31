package app.readylytics.health.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.validation.SettingsValidators
import app.readylytics.health.core.model.domain.validation.ValidationResult
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR

/**
 * When the resting HR is measured, relative to the end of the main sleep.
 *
 * Both values are applied together after a confirmation: every change recomputes the whole
 * history, because a resting HR is only comparable with a baseline from the same window.
 */
@Composable
fun RestingHrWindowSubsection(
    window: RestingHrWindow,
    controlsEnabled: Boolean,
    onWindowChanged: (RestingHrWindow) -> Unit,
) {
    var beforeMinutes by rememberSaveable(window.beforeMinutes) { mutableIntStateOf(window.beforeMinutes) }
    var afterMinutes by rememberSaveable(window.afterMinutes) { mutableIntStateOf(window.afterMinutes) }
    var isConfirming by rememberSaveable { mutableStateOf(false) }
    val draft = RestingHrWindow(beforeMinutes, afterMinutes)
    val validation = SettingsValidators.RESTING_HR_WINDOW_RULE.validate(draft)

    Column {
        WindowDescription()
        WindowMinutesSlider(
            label = stringResource(R.string.resting_hr_window_before_label),
            minutes = beforeMinutes,
            maxMinutes = RestingHrWindow.MAX_BEFORE_MINUTES,
            enabled = controlsEnabled,
            onMinutesChange = { beforeMinutes = it },
        )
        WindowMinutesSlider(
            label = stringResource(R.string.resting_hr_window_after_label),
            minutes = afterMinutes,
            maxMinutes = RestingHrWindow.MAX_AFTER_MINUTES,
            enabled = controlsEnabled,
            onMinutesChange = { afterMinutes = it },
        )
        if (validation is ValidationResult.Invalid) {
            Text(
                text = stringResource(R.string.resting_hr_window_too_short, RestingHrWindow.MIN_TOTAL_MINUTES),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium),
            )
        }
        Button(
            onClick = { isConfirming = true },
            shapes = ButtonDefaults.shapes(),
            enabled = controlsEnabled && draft != window && validation is ValidationResult.Valid,
            modifier = Modifier.align(Alignment.End).padding(horizontal = MaterialTheme.spacing.medium),
        ) {
            Text(stringResource(R.string.resting_hr_window_apply))
        }
    }

    if (isConfirming) {
        RestingHrWindowConfirmationDialog(
            onConfirm = {
                isConfirming = false
                onWindowChanged(draft)
            },
            onDismiss = { isConfirming = false },
        )
    }
}

@Composable
private fun WindowDescription() {
    Text(
        text = stringResource(R.string.resting_hr_window_title),
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.medium),
    )
    Text(
        text = stringResource(R.string.resting_hr_window_description),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.padding(
                horizontal = MaterialTheme.spacing.medium,
                vertical = MaterialTheme.spacing.small,
            ),
    )
}

@Composable
private fun WindowMinutesSlider(
    label: String,
    minutes: Int,
    maxMinutes: Int,
    enabled: Boolean,
    onMinutesChange: (Int) -> Unit,
) {
    ThresholdSliderItem(
        label = label,
        value = minutes.toFloat(),
        onValueChange = {
            onMinutesChange((it / RestingHrWindow.STEP_MINUTES).roundToInt() * RestingHrWindow.STEP_MINUTES)
        },
        valueRange = 0f..maxMinutes.toFloat(),
        steps = maxMinutes / RestingHrWindow.STEP_MINUTES - 1,
        displayValue = stringResource(R.string.resting_hr_window_minutes, minutes),
        enabled = enabled,
    )
}

@Composable
private fun RestingHrWindowConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.resting_hr_window_dialog_title)) },
        text = { Text(stringResource(R.string.resting_hr_window_dialog_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.resting_hr_window_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(CoreUiR.string.action_cancel)) }
        },
    )
}
