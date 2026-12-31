package app.readylytics.health.feature.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.SleepStageType
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.feature.sleep.R

private data class StageSegment(
    val stageType: String,
    val minutes: Int,
)

private val SEGMENT_GAP = 3.dp
private val INNER_CORNER = 4.dp

private fun SleepSessionData.stageSegments(): List<StageSegment> =
    listOf(
        StageSegment(SleepStageType.DEEP.value, deepSleepMinutes),
        StageSegment(SleepStageType.REM.value, remSleepMinutes),
        StageSegment(SleepStageType.LIGHT.value, lightSleepMinutes),
        StageSegment(SleepStageType.AWAKE.value, awakeMinutes),
    )

@Composable
fun SleepArchitectureBar(
    session: SleepSessionData?,
    modifier: Modifier = Modifier,
) {
    val segments = session?.stageSegments().orEmpty()
    if (segments.sumOf { it.minutes } == 0) {
        CalibrationBar(
            modifier = modifier,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    Column(modifier = modifier) {
        StageBar(segments.filter { it.minutes > 0 })
        Spacer(Modifier.height(MaterialTheme.spacing.small))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            segments.forEach { segment ->
                StageLegendItem(
                    color = sleepStageColor(segment.stageType, MaterialTheme.colorScheme),
                    label = stageDisplayName(segment.stageType),
                    duration = formatStageDuration(segment.minutes),
                )
            }
        }
    }
}

/** One segment per stage, sized by its share of the night; the bar's outer ends are fully round. */
@Composable
private fun StageBar(segments: List<StageSegment>) {
    val chartSummary = stringResource(R.string.chart_accessibility_sleep_architecture_summary)
    val colorScheme = MaterialTheme.colorScheme
    Canvas(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(MaterialTheme.dimens.miniBarHeight)
                .semantics { contentDescription = chartSummary },
    ) {
        val gap = SEGMENT_GAP.toPx()
        val available = size.width - gap * (segments.size - 1)
        val totalMinutes = segments.sumOf { it.minutes }
        val outer = CornerRadius(size.height / 2f)
        val inner = CornerRadius(INNER_CORNER.toPx())
        var x = 0f
        segments.forEachIndexed { index, segment ->
            val width = available * segment.minutes / totalMinutes
            val start = if (index == 0) outer else inner
            val end = if (index == segments.lastIndex) outer else inner
            val shape = RoundRect(Rect(x, 0f, x + width, size.height), start, end, end, start)
            drawPath(Path().apply { addRoundRect(shape) }, sleepStageColor(segment.stageType, colorScheme))
            x += width + gap
        }
    }
}

@Composable
internal fun CalibrationBar(
    modifier: Modifier = Modifier,
    color: Color,
    onSurfaceVariant: Color,
) {
    Column(modifier = modifier) {
        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(MaterialTheme.dimens.miniBarHeight),
        ) {
            drawRoundRect(
                color = color,
                cornerRadius = CornerRadius(size.height / 2f),
            )
        }
        Spacer(Modifier.height(MaterialTheme.spacing.small))
        Text(
            text = stringResource(R.string.message_sleep_no_data_calibrating),
            style = MaterialTheme.typography.labelSmall,
            color = onSurfaceVariant,
        )
    }
}

@Composable
private fun StageLegendItem(
    color: Color,
    label: String,
    duration: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(modifier = Modifier.size(8.dp)) {
            drawCircle(color = color)
        }
        Spacer(Modifier.width(MaterialTheme.spacing.extraSmall))
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = duration,
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
