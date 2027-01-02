package app.readylytics.health.feature.vitals.bodyfat

import androidx.annotation.StringRes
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
import app.readylytics.health.core.model.data.preferences.Gender
import app.readylytics.health.core.model.domain.display.MetricFormatter
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.ui.common.ScoreDialSkeleton
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.ReferenceKind
import app.readylytics.health.core.ui.components.ScrollingDetailScaffold
import app.readylytics.health.core.ui.components.TrendChart
import app.readylytics.health.core.ui.components.TrendChartData
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.TrendReference
import app.readylytics.health.core.ui.components.TrendValueFormat
import app.readylytics.health.core.ui.components.TrendZones
import app.readylytics.health.core.ui.components.metriccard.CardModeState
import app.readylytics.health.core.ui.components.metriccard.ScaleMetricCard
import app.readylytics.health.core.ui.components.metriccard.UniversalCardDisplayMode
import app.readylytics.health.core.ui.components.rememberChartViewport
import app.readylytics.health.feature.vitals.R
import app.readylytics.health.feature.vitals.common.DetailTrendSection
import app.readylytics.health.feature.vitals.common.detailCardPadding
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun BodyFatDetailRoute(
    onBack: () -> Unit,
    viewModel: BodyFatDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BodyFatDetailScreen(
        uiState = uiState,
        onBack = onBack,
        onRangeSelected = viewModel::onRangeSelected,
        onPreviousPage = viewModel::onPreviousPage,
        onNextPage = viewModel::onNextPage,
    )
}

@Composable
fun BodyFatDetailScreen(
    uiState: BodyFatDetailUiState,
    onBack: () -> Unit,
    onRangeSelected: (TimeRange) -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val chartViewport = rememberChartViewport(uiState.selectedRange) { scrollState.isScrollInProgress }

    ScrollingDetailScaffold(
        title = stringResource(R.string.label_body_fat_percentage),
        onBack = onBack,
        modifier = modifier,
        scrollState = scrollState,
    ) {
        BodyFatCard(uiState)
        DetailTrendSection(
            chartTitle = stringResource(R.string.label_body_fat_trend),
            selectedRange = uiState.selectedRange,
            onRangeSelected = onRangeSelected,
            isLoading = uiState.isLoading,
        ) {
            TrendChart(
                data = remember(uiState) { uiState.trendData() },
                format = TrendValueFormat(stringResource(CoreUiR.string.unit_percent), decimalPlaces = 1),
                viewport = chartViewport,
            )
        }

        if (uiState.historyItems.isNotEmpty()) {
            BodyFatHistorySection(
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
private fun BodyFatCard(uiState: BodyFatDetailUiState) {
    if (uiState.isLoading) {
        ScoreDialSkeleton(modifier = Modifier.detailCardPadding())
        return
    }
    if (uiState.referenceAxisMaximum <= 0f) return
    ScaleMetricCard(
        modifier = Modifier.detailCardPadding(),
        title = stringResource(R.string.label_body_fat),
        modeState = CardModeState.fixed(UniversalCardDisplayMode.GAUGE),
        rawValue = uiState.latestBodyFat,
        valueText = uiState.bodyFatDisplay ?: stringResource(CoreUiR.string.metric_value_unavailable),
        unitText = stringResource(CoreUiR.string.unit_percent),
        maxValue = uiState.referenceAxisMaximum * 2f,
        status = uiState.bodyFatStatus ?: MetricStatus.CALIBRATING,
        secondaryText = uiState.deltaBodyFatDisplay.resolveOrNull(),
        tooltip =
            stringResource(
                R.string.tooltip_body_fat_current,
                uiState.bodyFatDisplay ?: "—",
                MetricFormatter.formatBodyFatNumericOnly(uiState.referenceAxisMinimum),
                MetricFormatter.formatBodyFatNumericOnly(uiState.referenceAxisMaximum),
                MetricFormatter.formatBodyFatNumericOnly(uiState.referenceMidpoint),
                stringResource(uiState.gender.labelRes()),
            ),
    )
}

@StringRes
private fun Gender?.labelRes(): Int =
    when (this) {
        Gender.MALE -> CoreUiR.string.gender_male
        Gender.FEMALE -> CoreUiR.string.gender_female
        Gender.OTHER -> CoreUiR.string.gender_other
        Gender.PREFER_NOT_TO_SAY -> CoreUiR.string.gender_prefer_not_to_say
        null -> R.string.body_fat_reference_group_unset
    }

private fun BodyFatDetailUiState.trendData(): TrendChartData =
    TrendChartData(
        points = dailyBodyFat,
        period = TrendPeriod(rangeStartMs, selectedRange.days, selectedRange.granularity),
        reference = TrendReference(ReferenceKind.AVERAGE, averageBodyFat),
        zones = TrendZones(NormalRangeBasis.REFERENCE, chartZoneBands),
        summary = periodSummary,
    )
