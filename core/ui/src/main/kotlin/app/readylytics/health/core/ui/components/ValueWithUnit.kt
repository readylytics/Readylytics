package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import app.readylytics.health.core.designsystem.spacing

private val MIN_VALUE_FONT_SIZE = 16.sp

/** The main number of a card with its smaller unit on the same baseline. The number shrinks to fit. */
@Composable
fun ValueWithUnit(
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
    valueStyle: TextStyle = MaterialTheme.typography.displaySmallEmphasized,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    unitColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmall),
    ) {
        Text(
            text = value,
            style = valueStyle,
            color = valueColor,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = MIN_VALUE_FONT_SIZE, maxFontSize = valueStyle.fontSize),
            modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
        )
        if (unit.isNotBlank()) {
            Text(
                text = unit,
                style = MaterialTheme.typography.labelLarge,
                color = unitColor,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}
