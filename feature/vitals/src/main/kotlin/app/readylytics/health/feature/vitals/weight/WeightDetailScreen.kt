package app.readylytics.health.feature.vitals.weight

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
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.domain.model.BodyCompositionAssessment
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.toMetricStatus
import app.readylytics.health.core.model.domain.model.weightZoneBands
import app.readylytics.health.core.ui.common.DeltaDirection
import app.readylytics.health.core.ui.common.ScoreDialSkeleton
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.resolveOrNull
import app.readylytics.health.core.ui.components.ChartDefaults
import app.readylytics.health.core.ui.components.ScrollingDetailScaffold
import app.readylytics.health.core.ui.components.TrendChart
import app.readylytics.health.core.ui.components.metriccard.CardModeState
import app.readylytics.health.core.ui.components.metriccard.ScaleMetricCard
import app.readylytics.health.core.ui.components.metriccard.UniversalCardDisplayMode
import app.readylytics.health.feature.vitals.R
import app.readylytics.health.feature.vitals.common.DetailCardRow
import app.readylytics.health.feature.vitals.common.DetailTrendSection
import java.util.Locale
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR

private const val MAX_WEIGHT_KG = 150f
private const val MAX_WEIGHT_LBS = 330f
private const val MAX_BMI = 40f
private const val LBS_PER_KG = 2.20462
private const val CM_PER_INCH = 2.54f
private const val INCHES_PER_FOOT = 12

@Composable
fun WeightDetailRoute(
    onBack: () -> Unit,
    viewModel: WeightDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    WeightDetailScreen(
        uiState = uiState,
        onBack = onBack,
        onRangeSelected = viewModel::onRangeSelected,
        onPreviousPage = viewModel::onPreviousPage,
        onNextPage = viewModel::onNextPage,
    )
}

internal fun bmiCardStatus(bmi: Float?): MetricStatus =
    bmi
        ?.let(BodyCompositionAssessment::assessBmi)
        ?.status
        ?.toMetricStatus()
        ?: MetricStatus.CALIBRATING

@Composable
fun WeightDetailScreen(
    uiState: WeightDetailUiState,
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
    val weightBands = remember(uiState.heightCm, uiState.unitSystem) { uiState.displayWeightBands() }

    ScrollingDetailScaffold(
        title = stringResource(R.string.label_weight),
        onBack = onBack,
        modifier = modifier,
        scrollState = scrollState,
    ) {
        WeightCards(uiState)
        DetailTrendSection(
            chartTitle = stringResource(R.string.label_weight_trend),
            selectedRange = uiState.selectedRange,
            onRangeSelected = onRangeSelected,
            isLoading = uiState.isLoading,
        ) {
            TrendChart(
                points = uiState.dailyWeights,
                rangeStartMs = uiState.rangeStartMs,
                rangeDays = uiState.selectedRange.days,
                baselineUnit = stringResource(uiState.unitSystem.weightUnitRes),
                baseline = uiState.averageWeight,
                baselineLabel = stringResource(CoreUiR.string.label_average),
                baselineDecimalPlaces = 1,
                axisDecimalPlaces = 1,
                scrollState = chartScrollState,
                zoomState = chartZoomState,
                zoneBands = weightBands,
                parentScrollInProgress = { scrollState.isScrollInProgress },
                granularity = uiState.selectedRange.granularity,
                periodSummary = uiState.periodSummary,
                deltaDirection = DeltaDirection.HIGHER_IS_BETTER,
            )
        }

        if (uiState.historyItems.isNotEmpty()) {
            WeightHistorySection(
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
private fun WeightCards(uiState: WeightDetailUiState) {
    DetailCardRow {
        if (uiState.isLoading) {
            repeat(2) { ScoreDialSkeleton(modifier = Modifier.weight(1f)) }
        } else {
            WeightCard(uiState, Modifier.weight(1f))
            BmiCard(uiState, Modifier.weight(1f))
        }
    }
}

@Composable
private fun WeightCard(
    uiState: WeightDetailUiState,
    modifier: Modifier = Modifier,
) {
    val unitLabel = stringResource(uiState.unitSystem.weightUnitRes)
    ScaleMetricCard(
        modifier = modifier,
        title = stringResource(R.string.label_weight_unit_format, unitLabel),
        modeState = CardModeState.fixed(UniversalCardDisplayMode.GAUGE),
        rawValue = uiState.latestWeight,
        valueText = uiState.weightDisplay ?: stringResource(CoreUiR.string.metric_value_unavailable),
        unitText = unitLabel,
        maxValue = if (uiState.unitSystem == UnitSystem.METRIC) MAX_WEIGHT_KG else MAX_WEIGHT_LBS,
        status = bmiCardStatus(uiState.bmi),
        secondaryText = uiState.deltaWeightDisplay.resolveOrNull(),
        tooltip =
            stringResource(
                R.string.tooltip_weight_current,
                uiState.weightDisplay?.let { "$it $unitLabel" } ?: "—",
                uiState.heightCm?.let { formatHeight(it, uiState.unitSystem) } ?: "—",
            ),
    )
}

@Composable
private fun BmiCard(
    uiState: WeightDetailUiState,
    modifier: Modifier = Modifier,
) {
    ScaleMetricCard(
        modifier = modifier,
        title = stringResource(R.string.label_bmi),
        modeState = CardModeState.fixed(UniversalCardDisplayMode.GAUGE),
        rawValue = uiState.bmi,
        valueText = uiState.bmiDisplay ?: stringResource(CoreUiR.string.metric_value_unavailable),
        maxValue = MAX_BMI,
        status = bmiCardStatus(uiState.bmi),
        tooltip = stringResource(R.string.tooltip_bmi),
    )
}

private val UnitSystem.weightUnitRes: Int
    @StringRes get() = if (this == UnitSystem.METRIC) CoreUiR.string.unit_kg else CoreUiR.string.unit_lbs

/** BMI zones as weights for the user's height, in the unit that the chart shows. */
private fun WeightDetailUiState.displayWeightBands() =
    heightCm?.let { height ->
        val factor = if (unitSystem == UnitSystem.IMPERIAL) LBS_PER_KG else 1.0
        // Open ends are infinite and stay infinite when scaled.
        weightZoneBands(height).map { band ->
            band.copy(lowerBound = band.lowerBound * factor, upperBound = band.upperBound * factor)
        }
    }

private fun formatHeight(
    heightCm: Float,
    unitSystem: UnitSystem,
): String {
    if (unitSystem == UnitSystem.METRIC) return String.format(Locale.US, "%.0f cm", heightCm)
    val totalInches = (heightCm / CM_PER_INCH).roundToInt()
    return "${totalInches / INCHES_PER_FOOT}'${totalInches % INCHES_PER_FOOT}\""
}
