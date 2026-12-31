package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.supportingColor

private val MIN_VALUE_FONT_SIZE = 16.sp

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
    val valueStyle = MaterialTheme.typography.displaySmallEmphasized
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall),
        ) {
            Text(
                text = presentation.valueText,
                style = valueStyle,
                color = contentColor,
                maxLines = 1,
                autoSize =
                    TextAutoSize.StepBased(minFontSize = MIN_VALUE_FONT_SIZE, maxFontSize = valueStyle.fontSize),
                modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
            )
            if (presentation.unitText.isNotBlank()) {
                Text(
                    text = presentation.unitText,
                    style = MaterialTheme.typography.labelLarge,
                    color = presentation.colorStatus.supportingColor(),
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        if (pillText != null) {
            Spacer(Modifier.width(MaterialTheme.spacing.extraSmall))
            MetricDeltaPill(pillText, presentation)
        }
    }
}
