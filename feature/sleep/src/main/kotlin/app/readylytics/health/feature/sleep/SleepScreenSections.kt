package app.readylytics.health.feature.sleep

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.sleep.SleepChartConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepChartId
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import app.readylytics.health.core.ui.common.MetricCardSkeleton
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.ChartViewport
import app.readylytics.health.core.ui.components.SectionHeader
import app.readylytics.health.core.ui.components.TimeRangeSelector
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.rememberChartViewport
import app.readylytics.health.core.ui.components.reorder.ReorderableGrid
import app.readylytics.health.core.ui.components.reorder.ReorderableList
import app.readylytics.health.feature.sleep.R

@Composable
internal fun SleepTopCardSection(
    uiState: SleepUiState,
    callbacks: SleepLayoutCallbacks,
) {
    ReorderableGrid(
        items = uiState.sleepTopCardConfigurations,
        dataMap =
            rememberSleepTopCardDataMap(
                uiState = uiState,
                singleSessionVisual = uiState.latestSession,
                onDisplayModeChanged = callbacks.onTopCardDisplayModeChanged,
            ),
        isEditing = uiState.isManagingSleepTopCards,
        onItemReorder = callbacks.onReorderTopCards,
        onItemDropToRemove = { callbacks.onToggleTopCardVisibility(it, false) },
        fullWidthIds = SLEEP_TOP_CARD_FULL_WIDTH_IDS,
        verticalSpacing = MaterialTheme.spacing.pageSectionGapSmall,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    )
}

@Composable
internal fun SleepTrendSection(
    uiState: SleepUiState,
    pageScrollState: ScrollState,
    onRangeSelected: (TimeRange) -> Unit,
    callbacks: SleepLayoutCallbacks,
) {
    // Remembered even while the chart is hidden, so that showing it again keeps its scroll and zoom.
    val chartViewport = rememberChartViewport(uiState.selectedTrendRange) { pageScrollState.isScrollInProgress }
    val isTrendVisible =
        uiState.sleepChartConfigurations.any { it.isVisible && it.chartId == SleepChartId.SLEEP_DURATION_TREND }
    if (!isTrendVisible) return

    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
    SectionHeader(
        title = stringResource(R.string.sleep_trend_section_title),
        enabled = !uiState.isLoading,
    )
    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
    TrendRangeSelector(
        selectedRange = uiState.selectedTrendRange,
        enabled = !uiState.isLoading,
        onRangeSelected = onRangeSelected,
    )
    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
    ReorderableList(
        items = uiState.sleepChartConfigurations,
        dataMap =
            mapOf(
                SleepChartId.SLEEP_DURATION_TREND to
                    @Composable { _: SleepChartConfiguration ->
                        SleepTrendChartCard(uiState, chartViewport)
                    },
            ),
        isEditing = uiState.isManagingSleepCharts,
        onItemReorder = callbacks.onReorderCharts,
        onItemHide = { callbacks.onToggleChartVisibility(it, false) },
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    )
}

@Composable
private fun TrendRangeSelector(
    selectedRange: TimeRange,
    enabled: Boolean,
    onRangeSelected: (TimeRange) -> Unit,
) {
    TimeRangeSelector(
        selectedRange = selectedRange,
        onRangeSelected = onRangeSelected,
        enabled = enabled,
    )
}

@Composable
private fun SleepTrendChartCard(
    uiState: SleepUiState,
    viewport: ChartViewport,
) {
    if (uiState.isLoading) {
        SleepTrendSkeleton()
    } else {
        SleepTrendCard(
            chartData =
                SleepTrendChartData(
                    period =
                        TrendPeriod(
                            startMs = uiState.trendRangeStartMs,
                            days = uiState.selectedTrendRange.days,
                            granularity = uiState.selectedTrendRange.granularity,
                        ),
                    startOffsetPoints = uiState.trendStartOffsetPoints,
                    durationSpanPoints = uiState.trendDurationSpanPoints,
                    actualDurationPoints = uiState.trendActualDurationPoints,
                    trendDays = uiState.trendDays,
                    scoringZoneId = uiState.trendScoringZoneId,
                ),
            viewport = viewport,
            actualDurationSummary = uiState.trendActualDurationSummary,
        )
    }
}

@Composable
internal fun SleepMetricSection(
    uiState: SleepUiState,
    circadianConsistency: CircadianConsistencyResult,
    callbacks: SleepLayoutCallbacks,
) {
    if (uiState.sleepMetricCardConfigurations.none { it.isVisible }) return

    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))
    SectionHeader(title = stringResource(R.string.sleep_metrics_title))
    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))

    if (uiState.isLoading) {
        MetricsGridSkeleton(modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal))
    } else {
        ReorderableGrid(
            items = uiState.sleepMetricCardConfigurations,
            dataMap =
                rememberSleepMetricCardDataMap(
                    uiState,
                    circadianConsistency,
                    uiState.latestSession,
                    onDisplayModeChanged = callbacks.onMetricCardDisplayModeChanged,
                ),
            isEditing = uiState.isManagingSleepMetricCards,
            onItemReorder = callbacks.onReorderMetricCards,
            onItemDropToRemove = { callbacks.onToggleMetricCardVisibility(it, false) },
            fullWidthIds = emptySet(),
            verticalSpacing = MaterialTheme.spacing.pageSectionGapSmall,
            modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
        )
    }
}

@Composable
private fun MetricsGridSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.pageSectionGapSmall),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.pageSectionGapSmall),
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                MetricCardSkeleton()
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                MetricCardSkeleton()
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.pageSectionGapSmall),
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                MetricCardSkeleton()
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                MetricCardSkeleton()
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.pageSectionGapSmall),
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                MetricCardSkeleton()
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                MetricCardSkeleton()
            }
        }
    }
}
