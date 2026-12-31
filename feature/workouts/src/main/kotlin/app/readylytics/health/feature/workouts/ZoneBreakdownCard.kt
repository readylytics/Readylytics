package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.repository.WorkoutData
import app.readylytics.health.core.ui.common.valueWithUnit
import app.readylytics.health.core.ui.components.CardTitle
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.hrZoneColor
import app.readylytics.health.feature.workouts.R
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun ZoneBreakdownCard(
    workout: WorkoutData,
    modifier: Modifier = Modifier,
) {
    val totalMinutes = workout.durationMinutes.toFloat().coerceAtLeast(1f)
    val zones =
        listOf(
            5 to workout.zone5Minutes,
            4 to workout.zone4Minutes,
            3 to workout.zone3Minutes,
            2 to workout.zone2Minutes,
            1 to workout.zone1Minutes,
        )
    NeutralCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(MaterialTheme.spacing.medium)) {
            CardTitle(text = stringResource(R.string.workout_zones_title))
            Spacer(Modifier.height(MaterialTheme.spacing.smallMedium))
            zones.forEach { (zone, minutes) ->
                ZoneRow(stringResource(CoreUiR.string.hr_zone_n, zone), minutes, totalMinutes, hrZoneColor(zone))
            }
        }
    }
}

@Composable
private fun ZoneRow(
    label: String,
    minutes: Float,
    totalMinutes: Float,
    color: Color,
) {
    Row(
        // 3.dp: no grid token, preserves exact gap
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.width(52.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { (minutes / totalMinutes).coerceIn(0f, 1f) },
            modifier =
                Modifier
                    .weight(1f)
                    .height(10.dp)
                    .clip(MaterialTheme.shapes.extraSmall),
            color = color,
            trackColor = color.copy(alpha = 0.15f),
        )
        Spacer(Modifier.width(MaterialTheme.spacing.small))
        Text(
            text =
                valueWithUnit("%.0f".format(minutes), CoreUiR.string.unit_minutes),
            modifier = Modifier.width(44.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}
