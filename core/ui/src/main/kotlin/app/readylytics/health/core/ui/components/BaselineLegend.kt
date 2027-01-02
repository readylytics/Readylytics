package app.readylytics.health.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing

@Composable
fun BaselineLegend(
    value: Float?,
    unit: String,
    color: Color,
    modifier: Modifier = Modifier,
    label: String = "Baseline",
    decimalPlaces: Int = 0,
    unavailableValueLabel: String? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = 12.dp, height = 2.dp)
                    .background(color),
        )
        Spacer(Modifier.width(MaterialTheme.spacing.small))
        Text(
            text =
                requireNotNull(
                    formatBaselineLegendText(
                        value = value,
                        unit = unit,
                        label = label,
                        decimalPlaces = decimalPlaces,
                        unavailableValueLabel = unavailableValueLabel,
                    ),
                ),
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}
