package app.readylytics.health.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.ProgressButton

/** Full-width settings action with a line below that says what it does. */
@Composable
internal fun SettingsActionButton(
    text: String,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
    isInProgress: Boolean,
) {
    Column(
        modifier =
            Modifier.padding(
                horizontal = MaterialTheme.spacing.medium,
                vertical = MaterialTheme.spacing.smallMedium,
            ),
    ) {
        ProgressButton(
            text = text,
            onClick = onClick,
            enabled = enabled,
            isInProgress = isInProgress,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MaterialTheme.spacing.extraSmall),
        )
    }
}
