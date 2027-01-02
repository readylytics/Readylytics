package app.readylytics.health.feature.vitals.cardio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.scoring.domain.cardio.CooperCategory
import app.readylytics.health.core.scoring.domain.cardio.Vo2MaxSourceResolver
import app.readylytics.health.core.scoring.domain.cardio.toMetricStatus
import app.readylytics.health.core.ui.common.ScoreDialSkeleton
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.ReferenceKind
import app.readylytics.health.core.ui.components.ScrollingDetailScaffold
import app.readylytics.health.core.ui.components.StatusPill
import app.readylytics.health.core.ui.components.TonalPill
import app.readylytics.health.core.ui.components.TrendChart
import app.readylytics.health.core.ui.components.TrendChartData
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.TrendReference
import app.readylytics.health.core.ui.components.TrendValueFormat
import app.readylytics.health.core.ui.components.TrendZones
import app.readylytics.health.core.ui.components.ValueWithUnit
import app.readylytics.health.core.ui.components.rememberChartViewport
import app.readylytics.health.feature.vitals.R
import app.readylytics.health.feature.vitals.common.DetailTrendSection
import app.readylytics.health.feature.vitals.common.detailCardPadding
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun CardioFitnessDetailRoute(
    onBack: () -> Unit,
    viewModel: CardioFitnessDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    CardioFitnessDetailScreen(
        uiState = uiState,
        onBack = onBack,
        onRangeSelected = viewModel::onRangeSelected,
    )
}

@Composable
fun CardioFitnessDetailScreen(
    uiState: CardioFitnessDetailUiState,
    onBack: () -> Unit,
    onRangeSelected: (TimeRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val chartViewport = rememberChartViewport(uiState.selectedRange) { scrollState.isScrollInProgress }

    ScrollingDetailScaffold(
        title = stringResource(R.string.label_cardio_fitness),
        onBack = onBack,
        modifier = modifier,
        scrollState = scrollState,
    ) {
        CardioFitnessOverviewSection(uiState)
        DetailTrendSection(
            chartTitle = stringResource(R.string.label_cardio_fitness_trend),
            selectedRange = uiState.selectedRange,
            onRangeSelected = onRangeSelected,
            isLoading = uiState.isLoading,
        ) {
            TrendChart(
                data = remember(uiState) { uiState.trendData() },
                format = TrendValueFormat(stringResource(CoreUiR.string.unit_ml_kg_min), decimalPlaces = 1),
                viewport = chartViewport,
            )
        }
        CardioFitnessSupplementarySections(uiState)
        Spacer(Modifier.height(MaterialTheme.spacing.pageBottom))
    }
}

@Composable
private fun CardioFitnessOverviewSection(uiState: CardioFitnessDetailUiState) {
    val sectionModifier = Modifier.detailCardPadding()
    if (uiState.isLoading) {
        ScoreDialSkeleton(modifier = sectionModifier)
    } else {
        CardioFitnessOverviewCard(uiState = uiState, modifier = sectionModifier)
    }
}

@Composable
private fun CardioFitnessSupplementarySections(uiState: CardioFitnessDetailUiState) {
    if (uiState.isLoading) return

    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
    CooperLadderCard(
        uiState = uiState,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    )

    Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
    MethodologyCard(
        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    )
}

@Composable
private fun CardioFitnessOverviewCard(
    uiState: CardioFitnessDetailUiState,
    modifier: Modifier = Modifier,
) {
    val category = uiState.cooperCategory

    NeutralCard(modifier = modifier) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
            ValueWithUnit(
                value = uiState.vo2MaxDisplay ?: stringResource(CoreUiR.string.metric_value_unavailable),
                unit = stringResource(CoreUiR.string.unit_ml_kg_min),
                modifier = Modifier.semantics(mergeDescendants = true) {},
            )

            Spacer(Modifier.height(MaterialTheme.spacing.small))

            Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                if (category != null) {
                    StatusPill(label = stringResource(categoryLabelRes(category)), status = category.toMetricStatus())
                }
                sourceLabelRes(uiState.currentSource)?.let { labelRes ->
                    TonalPill(
                        text = stringResource(labelRes),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Shared with [CooperLadderCard] in CardioFitnessSupplementaryCards.kt. */
internal fun categoryLabelRes(category: CooperCategory): Int =
    when (category) {
        CooperCategory.SUPERIOR -> CoreUiR.string.cooper_category_superior
        CooperCategory.EXCELLENT -> CoreUiR.string.cooper_category_excellent
        CooperCategory.GOOD -> CoreUiR.string.cooper_category_good
        CooperCategory.FAIR -> CoreUiR.string.cooper_category_fair
        CooperCategory.POOR -> CoreUiR.string.cooper_category_poor
    }

private fun sourceLabelRes(source: String?): Int? =
    when (source) {
        Vo2MaxSourceResolver.SOURCE_WEARABLE -> CoreUiR.string.vo2_max_source_label_wearable
        Vo2MaxSourceResolver.SOURCE_ESTIMATED_UTH -> CoreUiR.string.vo2_max_source_label_estimated
        Vo2MaxSourceResolver.SOURCE_ESTIMATED_MATERKO_ADAPTED -> CoreUiR.string.vo2_max_source_label_materko_adapted
        else -> null
    }

private fun CardioFitnessDetailUiState.trendData(): TrendChartData =
    TrendChartData(
        points = dailyVo2Max,
        period = TrendPeriod(rangeStartMs, selectedRange.days, selectedRange.granularity),
        reference = TrendReference(ReferenceKind.AVERAGE, averageVo2Max),
        zones = TrendZones(NormalRangeBasis.REFERENCE, chartZoneBands),
    )
