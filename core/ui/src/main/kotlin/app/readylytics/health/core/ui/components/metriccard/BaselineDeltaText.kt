package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.ui.R
import kotlin.math.abs

/** Distance to the personal baseline as shown on metric cards, e.g. "↑ 3 bpm"; null without a baseline. */
@Composable
fun baselineDeltaText(
    delta: Int?,
    unit: String,
): String? =
    when {
        delta == null -> null
        delta > 0 -> "${stringResource(R.string.delta_up)} $delta $unit"
        delta < 0 -> "${stringResource(R.string.delta_down)} ${abs(delta)} $unit"
        else -> stringResource(R.string.delta_no_change)
    }
