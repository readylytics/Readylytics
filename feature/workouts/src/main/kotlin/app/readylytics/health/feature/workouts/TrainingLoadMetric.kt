package app.readylytics.health.feature.workouts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.ui.components.ConnectedChoiceRow

/**
 * Which series the training-load chart card (Workouts tab) currently displays.
 *
 * Kept as its own tiny file rather than folded into [WorkoutsStateFactory] / [WorkoutsUiState]
 * since [WorkoutsStateFactory.kt] is already above the 400-line soft target.
 */
enum class TrainingLoadMetric {
    ACWR,
    TSB,
}

@Composable
internal fun TrainingLoadMetricToggle(
    selectedMetric: TrainingLoadMetric,
    onMetricSelected: (TrainingLoadMetric) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConnectedChoiceRow(
        options = TrainingLoadMetric.entries,
        selected = selectedMetric,
        onSelected = onMetricSelected,
        label = { metric ->
            stringResource(
                when (metric) {
                    TrainingLoadMetric.ACWR -> R.string.training_load_metric_acwr
                    TrainingLoadMetric.TSB -> R.string.training_load_metric_tsb_toggle
                },
            )
        },
        modifier = modifier,
    )
}
