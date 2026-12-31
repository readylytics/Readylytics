package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.CardTitle
import app.readylytics.health.core.ui.components.NeutralCard

/**
 * Rendered in edit mode for a detail item that has no data for the current workout, so the
 * item stays visible and draggable in the reorderable grid.
 */
@Composable
fun WorkoutDetailItemPlaceholder(
    label: String,
    modifier: Modifier = Modifier,
) {
    NeutralCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacing.medium),
        ) {
            CardTitle(label)
            Text(
                text = stringResource(R.string.workout_detail_item_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
