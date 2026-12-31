package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.readylytics.health.core.model.domain.model.MetricStatus

@Composable
fun HistoryCardLayout(
    title: String,
    subtitle: String,
    pillLabel: String,
    pillStatus: MetricStatus,
    modifier: Modifier = Modifier,
) {
    NeutralCard(modifier = modifier.fillMaxWidth()) {
        ListItem(
            supportingContent = {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailingContent = {
                StatusPill(label = pillLabel, status = pillStatus)
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
