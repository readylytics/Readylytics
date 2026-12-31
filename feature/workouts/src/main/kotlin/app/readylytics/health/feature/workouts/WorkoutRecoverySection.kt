package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.CardHeader
import app.readylytics.health.core.ui.components.MetricTooltip
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.compactTouchTarget
import app.readylytics.health.feature.workouts.R

@Composable
fun WorkoutRecoverySection(uiState: WorkoutDetailUiState) {
    NeutralCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
            CardHeader(title = stringResource(R.string.workout_recovery_header)) {
                MetricTooltip(
                    description = stringResource(R.string.workout_recovery_tooltip_description),
                    modifier = Modifier.compactTouchTarget(),
                )
            }
            Spacer(modifier = Modifier.height(MaterialTheme.spacing.extraSmall))
            HrrItem(stringResource(R.string.workout_recovery_item_1min), uiState.hrr1Min, 18)
            HrrItem(stringResource(R.string.workout_recovery_item_2min), uiState.hrr2Min, 35)
            HrrItem(stringResource(R.string.workout_recovery_item_3min), uiState.hrr3Min, null)
        }
    }
}

@Composable
private fun HrrItem(
    label: String,
    drop: Int?,
    threshold: Int?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = MaterialTheme.spacing.extraSmall),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        if (drop != null) {
            val color =
                if ((threshold != null) &&
                    (drop >= threshold)
                ) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            Text(
                text = stringResource(R.string.workout_recovery_bpm_value, drop),
                style = MaterialTheme.typography.bodyLarge,
                color = color,
            )
        } else {
            Text(
                text = stringResource(R.string.workout_recovery_na),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
