package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.ValueWithUnit
import app.readylytics.health.core.ui.components.supportingColor

/**
 * Value and unit at the start, delta pill at the end. Every mode except the gauge uses this row, so
 * the value stays in place when the mode changes and lines up with the card next to it.
 */
@Composable
internal fun MetricValueRow(
    presentation: UniversalMetricPresentation,
    pillText: String?,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ValueWithUnit(
            value = presentation.valueText,
            unit = presentation.unitText,
            valueColor = contentColor,
            unitColor = presentation.colorStatus.supportingColor(),
            modifier = Modifier.weight(1f, fill = false),
        )
        if (pillText != null) {
            Spacer(Modifier.width(MaterialTheme.spacing.extraSmall))
            MetricDeltaPill(pillText, presentation)
        }
    }
}
