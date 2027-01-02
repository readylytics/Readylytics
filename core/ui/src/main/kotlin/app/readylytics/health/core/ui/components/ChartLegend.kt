package app.readylytics.health.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.model.domain.model.displayBounds
import app.readylytics.health.core.ui.R

private val SWATCH_WIDTH = 18.dp
private val BAND_SWATCH_HEIGHT = 10.dp

/** Names the normal range band and the dotted reference line of a trend chart. */
@Composable
fun ChartLegend(
    rangeLabel: String?,
    referenceLabel: String?,
    modifier: Modifier = Modifier,
) {
    if (rangeLabel == null && referenceLabel == null) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall),
    ) {
        if (rangeLabel != null) LegendEntry(rangeLabel) { NormalRangeSwatch() }
        if (referenceLabel != null) LegendEntry(referenceLabel) { ReferenceLineSwatch() }
    }
}

@Composable
private fun LegendEntry(
    label: String,
    swatch: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        swatch()
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NormalRangeSwatch() {
    Box(Modifier.size(SWATCH_WIDTH, BAND_SWATCH_HEIGHT).clip(CircleShape).background(normalRangeColor()))
}

@Composable
private fun ReferenceLineSwatch() {
    val color = referenceLineColor()
    Canvas(Modifier.size(SWATCH_WIDTH, BAND_SWATCH_HEIGHT)) {
        val stroke = dottedStroke { it.toPx() }
        drawLine(
            color = color,
            start = Offset(stroke.width, center.y),
            end = Offset(size.width, center.y),
            strokeWidth = stroke.width,
            cap = stroke.cap,
            pathEffect = stroke.pathEffect,
        )
    }
}

/** Describes the band of a metric judged by [this] basis, e.g. "Your range 25–30". */
@Composable
fun NormalRangeBasis.legendLabel(
    range: ZoneBand?,
    format: TrendValueFormat,
): String? {
    val bounds = range?.displayBounds(format.decimalPlaces)?.text(format) ?: return null
    return when (this) {
        NormalRangeBasis.PERSONAL_BASELINE -> stringResource(R.string.chart_legend_your_range, bounds)
        NormalRangeBasis.REFERENCE -> stringResource(R.string.chart_legend_optimal_range, bounds)
    }
}
