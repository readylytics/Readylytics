package app.readylytics.health.feature.vitals.steps

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.ScoreDialSkeleton
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.ReferenceKind
import app.readylytics.health.core.ui.components.ScrollingDetailScaffold
import app.readylytics.health.core.ui.components.StepsCard
import app.readylytics.health.core.ui.components.TrendChart
import app.readylytics.health.core.ui.components.TrendChartData
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.TrendReference
import app.readylytics.health.core.ui.components.TrendValueFormat
import app.readylytics.health.core.ui.components.rememberChartViewport
import app.readylytics.health.feature.vitals.common.DetailTrendSection
import app.readylytics.health.feature.vitals.common.detailCardPadding
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun StepDetailRoute(
    onBack: () -> Unit,
    viewModel: StepDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    StepDetailScreen(
        uiState = uiState,
        onBack = onBack,
        onRangeSelected = viewModel::onRangeSelected,
    )
}

@Composable
fun StepDetailScreen(
    uiState: StepDetailUiState,
    onBack: () -> Unit,
    onRangeSelected: (TimeRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val chartViewport = rememberChartViewport(uiState.selectedRange) { scrollState.isScrollInProgress }

    ScrollingDetailScaffold(
        title = stringResource(CoreUiR.string.label_daily_steps),
        onBack = onBack,
        modifier = modifier,
        scrollState = scrollState,
    ) {
        StepDetailCard(uiState)
        DetailTrendSection(
            chartTitle = stringResource(CoreUiR.string.label_daily_steps),
            selectedRange = uiState.selectedRange,
            onRangeSelected = onRangeSelected,
            isLoading = uiState.isLoading,
        ) {
            TrendChart(
                data = remember(uiState) { uiState.trendData() },
                format = TrendValueFormat(stringResource(CoreUiR.string.unit_steps)),
                viewport = chartViewport,
            )
        }

        Spacer(Modifier.height(MaterialTheme.spacing.pageBottom))
    }
}

@Composable
private fun StepDetailCard(uiState: StepDetailUiState) {
    if (uiState.isLoading) {
        ScoreDialSkeleton(modifier = Modifier.detailCardPadding())
    } else {
        StepsCard(
            stepCount = uiState.latestSummary?.stepCount,
            stepGoal = uiState.stepGoal,
            modifier = Modifier.detailCardPadding(),
            onClick = null,
        )
    }
}

private fun StepDetailUiState.trendData(): TrendChartData =
    TrendChartData(
        points = dailySteps,
        period = TrendPeriod(rangeStartMs, selectedRange.days, selectedRange.granularity),
        reference = TrendReference(ReferenceKind.GOAL, stepGoal.toFloat()),
        summary = periodSummary,
    )
