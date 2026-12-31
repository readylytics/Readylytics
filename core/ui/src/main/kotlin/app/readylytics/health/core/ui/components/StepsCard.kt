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
import app.readylytics.health.core.ui.components.metriccard.DailyBarColors
import app.readylytics.health.core.ui.components.metriccard.DailyBarLabels
import app.readylytics.health.core.ui.components.metriccard.MetricDailyBarsChart
import app.readylytics.health.core.ui.components.metriccard.MetricTrendChart
import app.readylytics.health.core.ui.components.metriccard.UniversalCardDisplayMode
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricHistory
import java.time.LocalDate

private val STEPS_TREND_HEIGHT = 56.dp
private val STEPS_DAILY_BARS_HEIGHT = 128.dp

private data class StepsChart(
    val mode: UniversalCardDisplayMode,
    val history: UniversalMetricHistory?,
    val today: LocalDate?,
)

@Composable
fun StepsCard(
    stepCount: Int?,
    stepGoal: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    mode: UniversalCardDisplayMode = UniversalCardDisplayMode.BAR,
    history: UniversalMetricHistory? = null,
    today: LocalDate? = null,
    headerAction: (@Composable () -> Unit)? = null,
) {
    val chart = StepsChart(mode, history, today)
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
            StepsCardContent(stepCount, stepGoal, chart, headerAction)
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
            StepsCardContent(stepCount, stepGoal, chart, headerAction)
        }
    }
}

@Composable
private fun StepsCardContent(
    stepCount: Int?,
    stepGoal: Int,
    chart: StepsChart,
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
        StepsChartSlot(stepCount, stepGoal, chart)
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.small))
        StepsCountRow(stepCount, stepGoal)
    }
}

@Composable
private fun StepsChartSlot(
    stepCount: Int?,
    stepGoal: Int,
    chart: StepsChart,
) {
    val colors = MaterialTheme.colorScheme
    when (chart.mode) {
        UniversalCardDisplayMode.TREND ->
            MetricTrendChart(
                history = chart.history,
                lineColor = colors.primary,
                contentColor = colors.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().height(STEPS_TREND_HEIGHT),
            )
        UniversalCardDisplayMode.DAILY_BARS ->
            MetricDailyBarsChart(
                history = chart.history,
                colors = DailyBarColors(colors.primary, colors.onPrimary, colors.onSurfaceVariant),
                labels = DailyBarLabels(isWide = true, today = chart.today),
                modifier = Modifier.fillMaxWidth().height(STEPS_DAILY_BARS_HEIGHT),
            )
        UniversalCardDisplayMode.GAUGE,
        UniversalCardDisplayMode.BAR,
        UniversalCardDisplayMode.VALUE,
        -> StepsBar(stepCount, stepGoal)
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
