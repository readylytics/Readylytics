package app.readylytics.health.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.neutralCardColors
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun InsightCard(
    title: String,
    body: String,
    icon: ImageVector,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onShowDetails: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = neutralCardColors(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.spacing.medium, vertical = MaterialTheme.spacing.smallMedium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(MaterialTheme.dimens.iconStandard),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(MaterialTheme.spacing.smallMedium))
            Column(
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onShowDetails != null) {
                InsightAction(
                    icon = Icons.Default.Info,
                    description =
                        stringResource(CoreUiR.string.insight_detail_show_explanation_format, title),
                    onClick = onShowDetails,
                )
            }
            InsightAction(
                icon = Icons.Default.Close,
                description = stringResource(CoreUiR.string.insight_dismiss_description),
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun InsightAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(MaterialTheme.dimens.iconContainerLarge),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun InsightRerunCard(
    text: String,
    icon: ImageVector,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onRestore,
        modifier =
            modifier
                .fillMaxWidth()
                .height(MaterialTheme.dimens.avatarMedium),
        shape = MaterialTheme.shapes.large,
        colors = neutralCardColors(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(MaterialTheme.dimens.avatarMedium)
                    .padding(horizontal = MaterialTheme.spacing.medium),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = stringResource(app.readylytics.health.core.ui.R.string.insight_rerun_description),
                modifier = Modifier.size(MaterialTheme.dimens.iconMedium),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(MaterialTheme.spacing.small))
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
