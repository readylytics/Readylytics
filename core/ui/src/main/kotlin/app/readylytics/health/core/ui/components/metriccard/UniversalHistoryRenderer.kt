package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.components.containerColor
import app.readylytics.health.core.ui.components.gaugeColor
import app.readylytics.health.core.ui.components.supportingColor

private const val MAX_FONT_SCALE_WITH_CAPTION = 1.3f

/**
 * Trend and Daily bars modes: value row on top, the last days as a chart below. A delta pill sits
 * beside the value; longer plain secondary text goes under the chart so it is not squeezed.
 *
 * @param chartMode [UniversalCardDisplayMode.DAILY_BARS] draws bars, any other mode the line.
 */
@Composable
internal fun UniversalHistoryRenderer(
    presentation: UniversalMetricPresentation,
    history: UniversalMetricHistory?,
    chartMode: UniversalCardDisplayMode,
    secondaryUsesPill: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val secondaryText = presentation.secondaryText?.takeIf(String::isNotBlank)
    val chartColor =
        if (presentation.visual.progressFraction() == null) {
            contentColor
        } else {
            presentation.colorStatus.gaugeColor()
        }

    Column(modifier = modifier.fillMaxSize()) {
        HistoryValueRow(
            presentation = presentation,
            pillText = secondaryText.takeIf { secondaryUsesPill },
            contentColor = contentColor,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.extraSmall))
        val chartModifier = Modifier.fillMaxWidth().weight(1f)
        if (chartMode == UniversalCardDisplayMode.DAILY_BARS) {
            MetricDailyBarsChart(
                history = history,
                colors = DailyBarColors(chartColor, presentation.colorStatus.containerColor(), contentColor),
                modifier = chartModifier,
            )
        } else {
            MetricTrendChart(history, chartColor, contentColor, chartModifier)
        }
        // The chart wins over the caption at large font sizes; screen readers still get the text.
        val hasRoomForCaption = LocalDensity.current.fontScale <= MAX_FONT_SCALE_WITH_CAPTION
        if (secondaryText != null && !secondaryUsesPill && hasRoomForCaption) {
            Text(
                text = secondaryText,
                style = MaterialTheme.typography.bodySmall,
                color = presentation.colorStatus.supportingColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HistoryValueRow(
    presentation: UniversalMetricPresentation,
    pillText: String?,
    contentColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall),
    ) {
        Text(
            text = presentation.valueText,
            style = MaterialTheme.typography.headlineMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alignByBaseline(),
        )
        if (presentation.unitText.isNotBlank()) {
            Text(
                text = presentation.unitText,
                style = MaterialTheme.typography.labelSmall,
                color = presentation.colorStatus.supportingColor(),
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Box(
            modifier = Modifier.weight(1f).align(Alignment.CenterVertically),
            contentAlignment = Alignment.CenterEnd,
        ) {
            pillText?.let { UniversalMetricDeltaPill(it) }
        }
    }
}

@Composable
internal fun HistoryEmptyState(
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        Text(
            text = stringResource(R.string.trend_not_enough_data),
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Screen-reader suffix describing which chart of the last days, if any, is shown. */
@Composable
internal fun historyAccessibilitySuffix(
    mode: UniversalCardDisplayMode,
    history: UniversalMetricHistory?,
): String {
    val isBars = mode == UniversalCardDisplayMode.DAILY_BARS
    if (mode != UniversalCardDisplayMode.TREND && !isBars) return ""
    val isShown = history != null && if (isBars) history.canDrawBars else history.canDrawLine
    return when {
        !isShown -> stringResource(R.string.semantics_trend_unavailable)
        isBars -> stringResource(R.string.semantics_daily_bars_available, history.values.size)
        else -> stringResource(R.string.semantics_trend_available, history.values.size)
    }
}
