package app.readylytics.health.feature.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.SleepStageType
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.repository.SleepStageData
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.components.DataPointTooltip
import app.readylytics.health.core.ui.components.detectLongPressSelection
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SleepStagesChart(
    session: SleepSessionData?,
    modifier: Modifier = Modifier,
    stageTimeline: List<SleepStageData> = emptyList(),
) {
    val colorScheme = MaterialTheme.colorScheme
    if (session == null) {
        CalibrationBar(
            modifier = modifier,
            color = colorScheme.surfaceContainerHighest,
            onSurfaceVariant = colorScheme.onSurfaceVariant,
        )
        return
    }

    val zoneId = LocalScoringZone.current
    val night = remember(session, stageTimeline, zoneId) { SleepStagesNight.of(session, stageTimeline, zoneId) }
    val selectedSegment = remember { mutableStateOf<SelectedSegmentState?>(null) }
    LaunchedEffect(session) { selectedSegment.value = null }

    Row(modifier = modifier.fillMaxWidth()) {
        SleepStagesLaneLabels(stageDurations = night.stageDurations, colorScheme = colorScheme)
        SleepStagesTimeline(night, selectedSegment, Modifier.weight(1f))
    }
}

/** One night prepared for drawing. */
private data class SleepStagesNight(
    val session: SleepSessionData,
    val mergedTimeline: List<SleepStageData>,
    val stageDurations: Map<String, Int>,
    val labelTimestamps: List<Long>,
) {
    val durationMs: Long = (session.endTime - session.startTime).coerceAtLeast(1L)

    /** Nights longer than nine hours scroll sideways, so short stages stay readable. */
    val needsScroll: Boolean = durationMs > NINE_HOURS_MS
    val widthFactor: Float = if (needsScroll) durationMs.toFloat() / NINE_HOURS_MS.toFloat() else 1f

    companion object {
        fun of(
            session: SleepSessionData,
            stageTimeline: List<SleepStageData>,
            zoneId: ZoneId,
        ) = SleepStagesNight(
            session = session,
            mergedTimeline = mergeConsecutiveStages(stageTimeline.sortedBy { it.startTime }),
            stageDurations =
                stageTimeline
                    .groupBy { it.stageType }
                    .mapValues { (_, stages) -> stages.sumOf { it.durationMinutes } },
            labelTimestamps = getLabelTimestamps(session.startTime, session.endTime, zoneId),
        )
    }
}

@Composable
private fun SleepStagesTimeline(
    night: SleepStagesNight,
    selection: MutableState<SelectedSegmentState?>,
    modifier: Modifier = Modifier,
) {
    val zoneId = LocalScoringZone.current
    val timeFormatter =
        remember(zoneId) {
            DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zoneId)
        }
    val selectedSegment = selection.value
    val stageName = selectedSegment?.let { stageDisplayName(it.stage.stageType) }
    val duration = selectedSegment?.let { formatStageDuration(it.stage.durationMinutes) }
    val scrollState = rememberScrollState()

    BoxWithConstraints(modifier = modifier) {
        val chartWidth = maxWidth * night.widthFactor
        val tooltipData by rememberSleepStagesTooltipData(
            selectedSegment = selectedSegment,
            viewportWidthPx = constraints.maxWidth,
            scrollOffsetPx = { scrollState.value },
            selectedStageName = stageName,
            selectedDurationStr = duration,
            timeFormatter = timeFormatter,
        )

        Column(modifier = if (night.needsScroll) Modifier.horizontalScroll(scrollState) else Modifier) {
            SleepStagesCanvas(
                night = night,
                chartWidth = chartWidth,
                selection = selection,
                selectionDescription =
                    rememberSleepStagesStateDescription(
                        selectedSegment = selectedSegment,
                        timeFormatter = timeFormatter,
                        selectedStageName = stageName,
                        selectedDurationStr = duration,
                    ),
            )
            Spacer(modifier = Modifier.height(MaterialTheme.spacing.small))
            SleepStagesXAxis(
                labelTimestamps = night.labelTimestamps,
                timeFormatter = timeFormatter,
                sessionStartTime = night.session.startTime,
                sessionDurationMs = night.durationMs,
                chartWidth = chartWidth,
                colorScheme = MaterialTheme.colorScheme,
            )
        }

        tooltipData?.let { data ->
            DataPointTooltip(isVisible = true, data = data, onDismissRequest = { selection.value = null })
        }
    }
}

@Composable
private fun SleepStagesCanvas(
    night: SleepStagesNight,
    chartWidth: Dp,
    selection: MutableState<SelectedSegmentState?>,
    selectionDescription: String,
) {
    val session = night.session
    val colorScheme = MaterialTheme.colorScheme
    val hapticFeedback = LocalHapticFeedback.current
    val chartSummary = stringResource(R.string.chart_accessibility_sleep_stages_summary)
    val customActionsList =
        rememberSleepStagesCustomActions(
            selectedSegment = selection.value,
            mergedTimeline = night.mergedTimeline,
            session = session,
            chartWidth = chartWidth,
            onSelectSegment = { selection.value = it },
        )
    Canvas(
        modifier =
            Modifier
                .width(chartWidth)
                .height(CHART_TOTAL_HEIGHT)
                .testTag("SleepStagesChartCanvas")
                .semantics {
                    contentDescription = chartSummary
                    stateDescription = selectionDescription
                    customActions = customActionsList
                }.pointerInput(night) {
                    detectLongPressSelection(hapticFeedback, selection) { touch ->
                        StageGeometry(
                            session = session,
                            canvasWidth = size.width.toFloat(),
                            laneHeightPx = LANE_HEIGHT.toPx(),
                            insetPx = SHAPE_INSET.toPx(),
                            minWidthPx = MIN_SHAPE_WIDTH.toPx(),
                        ).segmentAt(touch, night.mergedTimeline)
                    }
                },
    ) {
        renderSleepStagesCanvas(
            session = session,
            mergedTimeline = night.mergedTimeline,
            labelTimestamps = night.labelTimestamps,
            sessionDurationMs = night.durationMs,
            selectedSegment = selection.value,
            colorScheme = colorScheme,
        )
    }
}

@Preview(showBackground = true)
@Composable
fun SleepStagesChartPreview() {
    val startTime = 1716159600000L // 2024-05-20 01:00:00 UTC
    val endTime = 1716188400000L // 2024-05-20 09:00:00 UTC

    val session =
        SleepSessionData(
            id = "session1",
            deviceName = "Preview Device",
            startTime = startTime,
            endTime = endTime,
            durationMinutes = 8 * 60,
            efficiency = 0.9f,
            deepSleepMinutes = 60,
            lightSleepMinutes = 300,
            remSleepMinutes = 60,
            awakeMinutes = 60,
            sleepScore = 85f,
            startZoneOffsetSeconds = 0,
            endZoneOffsetSeconds = 0,
        )

    val stageTimeline =
        listOf(
            SleepStageData(SleepStageType.AWAKE.value, startTime, startTime + 15 * 60_000L, 15),
            SleepStageData(SleepStageType.LIGHT.value, startTime + 15 * 60_000L, startTime + 60 * 60_000L, 45),
            SleepStageData(SleepStageType.DEEP.value, startTime + 60 * 60_000L, startTime + 120 * 60_000L, 60),
            SleepStageData(SleepStageType.REM.value, startTime + 120 * 60_000L, startTime + 150 * 60_000L, 30),
            SleepStageData(SleepStageType.LIGHT.value, startTime + 150 * 60_000L, startTime + 270 * 60_000L, 120),
            SleepStageData(SleepStageType.DEEP.value, startTime + 270 * 60_000L, startTime + 330 * 60_000L, 60),
            SleepStageData(SleepStageType.REM.value, startTime + 330 * 60_000L, startTime + 360 * 60_000L, 30),
            SleepStageData(SleepStageType.LIGHT.value, startTime + 360 * 60_000L, startTime + 470 * 60_000L, 110),
            SleepStageData(SleepStageType.AWAKE.value, startTime + 470 * 60_000L, startTime + 480 * 60_000L, 10),
        )

    MaterialTheme {
        SleepStagesChart(session = session, stageTimeline = stageTimeline)
    }
}
