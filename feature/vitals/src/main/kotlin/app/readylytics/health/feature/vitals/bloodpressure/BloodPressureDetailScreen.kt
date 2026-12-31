package app.readylytics.health.feature.vitals.bloodpressure

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.BloodPressureStatus
import app.readylytics.health.core.ui.common.ScoreDialSkeleton
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.ChartDefaults
import app.readylytics.health.core.ui.components.LabeledPeriodAverage
import app.readylytics.health.core.ui.components.PeriodAverageSummaryGroup
import app.readylytics.health.core.ui.components.ScrollingDetailScaffold
import app.readylytics.health.core.ui.components.metriccard.CardModeState
import app.readylytics.health.core.ui.components.metriccard.ScaleMetricCard
import app.readylytics.health.core.ui.components.metriccard.UniversalCardDisplayMode
import app.readylytics.health.feature.vitals.R
import app.readylytics.health.feature.vitals.common.DetailCardRow
import app.readylytics.health.feature.vitals.common.DetailTrendSection
import app.readylytics.health.feature.vitals.common.computeBloodPressureDelta
import app.readylytics.health.feature.vitals.common.formatBloodPressureDelta
import app.readylytics.health.core.ui.R as CoreUiR

private const val SYSTOLIC_TARGET = 120
private const val DIASTOLIC_TARGET = 80

@Composable
fun BloodPressureDetailRoute(
    onBack: () -> Unit,
    viewModel: BloodPressureDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BloodPressureDetailScreen(
        uiState = uiState,
        onBack = onBack,
        onRangeSelected = viewModel::onRangeSelected,
        onPreviousPage = viewModel::onPreviousPage,
        onNextPage = viewModel::onNextPage,
    )
}

@Composable
fun BloodPressureDetailScreen(
    uiState: BloodPressureDetailUiState,
    onBack: () -> Unit,
    onRangeSelected: (TimeRange) -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (chartScrollState, chartZoomState) =
        ChartDefaults.rememberChartState(
            rangeDays = uiState.selectedRange.days,
            key = uiState.selectedRange,
        )
    val scrollState = rememberScrollState()

    ScrollingDetailScaffold(
        title = stringResource(R.string.label_blood_pressure),
        onBack = onBack,
        modifier = modifier,
        scrollState = scrollState,
    ) {
        BloodPressureCards(uiState)
        DetailTrendSection(
            chartTitle = stringResource(R.string.label_blood_pressure_trend),
            selectedRange = uiState.selectedRange,
            onRangeSelected = onRangeSelected,
            isLoading = uiState.isLoading,
        ) {
            BloodPressureSplitChart(
                systolicPoints = uiState.dailySystolic,
                diastolicPoints = uiState.dailyDiastolic,
                period =
                    BloodPressurePeriod(
                        startMs = uiState.rangeStartMs,
                        days = uiState.selectedRange.days,
                        granularity = uiState.selectedRange.granularity,
                    ),
                scrollState = chartScrollState,
                zoomState = chartZoomState,
                parentScrollInProgress = { scrollState.isScrollInProgress },
            )
            BloodPressureAverages(uiState)
        }

        if (uiState.historyItems.isNotEmpty()) {
            BloodPressureHistorySection(
                items = uiState.historyItems,
                currentPage = uiState.currentPage,
                totalPages = uiState.totalPages,
                onPreviousPage = onPreviousPage,
                onNextPage = onNextPage,
            )
        }

        Spacer(Modifier.height(MaterialTheme.spacing.pageBottom))
    }
}

@Composable
private fun BloodPressureCards(uiState: BloodPressureDetailUiState) {
    DetailCardRow {
        if (uiState.isLoading) {
            repeat(2) { ScoreDialSkeleton(modifier = Modifier.weight(1f)) }
        } else {
            ScaleMetricCard(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.label_systolic),
                rawValue = uiState.latestSystolic?.toFloat(),
                valueText =
                    uiState.latestSystolic?.toString() ?: stringResource(CoreUiR.string.metric_value_unavailable),
                unitText = stringResource(CoreUiR.string.unit_mmHg),
                maxValue = 200f,
                modeState = CardModeState.fixed(UniversalCardDisplayMode.GAUGE),
                status = uiState.systolicStatus,
                secondaryText =
                    computeBloodPressureDelta(
                        uiState.latestSystolic,
                        SYSTOLIC_TARGET,
                    )?.let { formatBloodPressureDelta(it) },
                tooltip = stringResource(R.string.tooltip_blood_pressure_systolic),
            )
            ScaleMetricCard(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.label_diastolic),
                rawValue = uiState.latestDiastolic?.toFloat(),
                valueText =
                    uiState.latestDiastolic?.toString() ?: stringResource(CoreUiR.string.metric_value_unavailable),
                unitText = stringResource(CoreUiR.string.unit_mmHg),
                maxValue = 120f,
                modeState = CardModeState.fixed(UniversalCardDisplayMode.GAUGE),
                status = uiState.diastolicStatus,
                secondaryText =
                    computeBloodPressureDelta(
                        uiState.latestDiastolic,
                        DIASTOLIC_TARGET,
                    )?.let { formatBloodPressureDelta(it) },
                tooltip = stringResource(R.string.tooltip_blood_pressure_diastolic),
            )
        }
    }
    if (uiState.isLoading) return
    uiState.bloodPressureStatus?.let { status ->
        Text(
            text = stringResource(bloodPressureStatusLabelRes(status)),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = MaterialTheme.spacing.pageHorizontal,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BloodPressureAverages(uiState: BloodPressureDetailUiState) {
    val systolicSummary = uiState.systolicPeriodSummary ?: return
    val diastolicSummary = uiState.diastolicPeriodSummary ?: return
    PeriodAverageSummaryGroup(
        primary =
            LabeledPeriodAverage(
                label = stringResource(R.string.label_systolic),
                color = BloodPressureSeries.SYSTOLIC.color(),
                summary = systolicSummary,
            ),
        secondary =
            LabeledPeriodAverage(
                label = stringResource(R.string.label_diastolic),
                color = BloodPressureSeries.DIASTOLIC.color(),
                summary = diastolicSummary,
            ),
        unit = stringResource(CoreUiR.string.unit_mmHg),
        decimalPlaces = 0,
    )
}

@StringRes
internal fun bloodPressureStatusLabelRes(status: BloodPressureStatus): Int =
    when (status) {
        BloodPressureStatus.Optimal -> R.string.bp_status_normal
        BloodPressureStatus.Neutral -> R.string.bp_status_elevated
        BloodPressureStatus.HypertensionStage1 -> R.string.bp_status_stage1
        BloodPressureStatus.HypertensionStage2 -> R.string.bp_status_stage2
    }
