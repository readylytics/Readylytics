package app.readylytics.health.feature.dashboard.recommendation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.CardHeader
import app.readylytics.health.core.ui.components.MetricTooltip
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.compactTouchTarget

/**
 * Dashboard card showing the day's HRV-guided workout recommendation.
 *
 * Purely presentational: it consumes [WorkoutRecommendationPresentation] (already-resolved,
 * localized strings) and an [onWorkoutClick] callback carrying the clicked example's stable
 * workout id. It calculates no recommendation logic, reads no `DailySummary` or
 * `WorkoutRecommendationSnapshot`, and imports nothing from `:app` — all of that mapping happens
 * in the app-owned content slot that calls this composable.
 *
 * The info action uses the same transient tooltip pattern as the other dashboard cards.
 */
@Composable
fun WorkoutRecommendationCard(
    presentation: WorkoutRecommendationPresentation,
    onWorkoutClick: (String) -> Unit,
) {
    NeutralCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.spacing.medium, vertical = MaterialTheme.spacing.smallMedium),
        ) {
            CardHeader(title = presentation.title) {
                MetricTooltip(description = presentation.info, modifier = Modifier.compactTouchTarget())
            }
            Spacer(modifier = Modifier.height(MaterialTheme.spacing.extraSmall))
            Text(
                text = presentation.category,
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (presentation.explanation.isNotBlank()) {
                Spacer(modifier = Modifier.height(MaterialTheme.spacing.small))
                Text(
                    text = presentation.explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (presentation.examples.isNotEmpty()) {
                Spacer(modifier = Modifier.height(MaterialTheme.spacing.smallMedium))
                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                    presentation.examples.forEach { example ->
                        WorkoutRecommendationExampleRow(example = example, onWorkoutClick = onWorkoutClick)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutRecommendationExampleRow(
    example: WorkoutRecommendationExamplePresentation,
    onWorkoutClick: (String) -> Unit,
) {
    ListItem(
        onClick = { onWorkoutClick(example.workoutId) },
        supportingContent =
            example.recordedSessionDescription.takeIf { it.isNotBlank() }?.let { description ->
                { Text(description) }
            },
        leadingContent =
            example.activityIcon?.let { icon ->
                { Icon(imageVector = icon, contentDescription = null) }
            },
        trailingContent = {
            Icon(imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.large),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        modifier = Modifier.fillMaxWidth().semantics { onClick(label = example.openWorkoutLabel, action = null) },
    ) {
        Text(example.typeLabel, style = MaterialTheme.typography.titleMedium)
    }
}
