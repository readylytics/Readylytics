package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.repository.WorkoutData
import app.readylytics.health.core.model.domain.scoring.WorkoutHrQuality
import app.readylytics.health.core.model.domain.workouts.detail.ExerciseTypeMapper
import app.readylytics.health.core.ui.common.DateFormatUtils
import app.readylytics.health.core.ui.common.LocalScoringZone
import java.time.Instant

@Composable
fun WorkoutDetailHeader(
    workout: WorkoutData,
    modifier: Modifier = Modifier,
) {
    val exerciseType = remember(workout.exerciseType) { ExerciseTypeMapper.fromRaw(workout.exerciseType) }

    val zone = LocalScoringZone.current
    val (start, end, date) =
        remember(workout.startTime, workout.endTime, zone) {
            val startInstant = Instant.ofEpochMilli(workout.startTime).atZone(zone)
            val endInstant = Instant.ofEpochMilli(workout.endTime).atZone(zone)
            Triple(
                startInstant.format(DateFormatUtils.getWorkoutTimeFormatter()),
                endInstant.format(DateFormatUtils.getWorkoutTimeFormatter()),
                startInstant.format(DateFormatUtils.getWorkoutDateFormatter()),
            )
        }
    val headerTime = remember(start, end, workout.durationMinutes) { "$start - $end (${workout.durationMinutes} min)" }

    val hasHeaderContent = date.isNotBlank() && headerTime.isNotBlank()

    if (!hasHeaderContent) return

    Column(modifier) {
        Text(
            text = stringResource(exerciseType.displayNameResId),
            style = MaterialTheme.typography.headlineMediumEmphasized,
        )
        Text(
            text = date,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = headerTime,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (workout.isMissingFromLoad()) {
            Text(
                text = stringResource(R.string.workout_load_not_counted),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Scored without usable heart rate, so the day's training load leaves this workout out. */
internal fun WorkoutData.isMissingFromLoad(): Boolean = modelTrimpQuality == WorkoutHrQuality.UNAVAILABLE.name
