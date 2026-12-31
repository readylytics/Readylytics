package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.metriccard.MetricTrendChart
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricTrend

private val STEPS_TREND_HEIGHT = 56.dp

@Composable
fun StepsCard(
    stepCount: Int?,
    stepGoal: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trend: UniversalMetricTrend? = null,
    headerAction: (@Composable () -> Unit)? = null,
) {
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier =
                modifier
                    .fillMaxWidth()
                    .semantics { role = Role.Button },
            shape = MaterialTheme.shapes.large,
            colors =
                CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
        ) {
            StepsCardContent(stepCount, stepGoal, trend, headerAction)
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors =
                CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
        ) {
            StepsCardContent(stepCount, stepGoal, trend, headerAction)
        }
    }
}

@Composable
private fun StepsCardContent(
    stepCount: Int?,
    stepGoal: Int,
    trend: UniversalMetricTrend?,
    headerAction: (@Composable () -> Unit)?,
) {
    Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics { heading() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(app.readylytics.health.core.ui.R.string.label_daily_steps),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            headerAction?.let { action ->
                // Unbounded so the 48dp touch target does not make the header row taller.
                Box(
                    modifier = Modifier.size(MaterialTheme.dimens.iconStandard).wrapContentSize(unbounded = true),
                    contentAlignment = Alignment.Center,
                ) {
                    action()
                }
            }
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.smallMedium))
        if (trend != null) {
            MetricTrendChart(
                trend = trend,
                lineColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().height(STEPS_TREND_HEIGHT),
            )
        } else {
            StepsBar(stepCount, stepGoal)
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.small))
        StepsCountRow(stepCount, stepGoal)
    }
}

@Composable
private fun StepsBar(
    stepCount: Int?,
    stepGoal: Int,
) {
    val count = stepCount ?: 0
    val max = stepGoal / GOAL_FILL_CAP_FRACTION
    M3MetricBar(
        progressFraction = (count.toFloat() / max.coerceAtLeast(1f)).coerceIn(0f, 1f),
        activeColor = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.secondaryContainer,
        barHeight = MaterialTheme.dimens.miniBarHeight,
        markerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        showMarker = true,
        animateProgress = false,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StepsCountRow(
    stepCount: Int?,
    stepGoal: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${stepCount ?: 0}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(MaterialTheme.spacing.extraSmall))
        Text(
            text = "/ $stepGoal",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
