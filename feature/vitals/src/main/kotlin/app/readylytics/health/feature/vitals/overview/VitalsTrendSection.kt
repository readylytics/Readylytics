package app.readylytics.health.feature.vitals.overview

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.preferences.UnitSystem
import app.readylytics.health.core.model.domain.vitals.VitalsChartConfiguration
import app.readylytics.health.core.model.domain.vitals.VitalsChartId
import app.readylytics.health.core.ui.common.CardLoader
import app.readylytics.health.core.ui.common.DeltaDirection
import app.readylytics.health.core.ui.common.SkeletonCard
import app.readylytics.health.core.ui.components.ChartConfigurationsList
import app.readylytics.health.core.ui.components.ChartDataMap
import app.readylytics.health.core.ui.components.ChartViewport
import app.readylytics.health.core.ui.components.ReorderableChartList
import app.readylytics.health.core.ui.components.TrendCard
import app.readylytics.health.core.ui.components.TrendChart
import app.readylytics.health.core.ui.components.TrendValueFormat
import app.readylytics.health.feature.vitals.R
import app.readylytics.health.core.ui.R as CoreUiR

private val CHART_SKELETON_HEIGHT = 250.dp

/**
 * The four Vico trend charts (HRV, RHR, SpO2, body temperature) on the Vitals screen. Takes only
 * [VitalsChartInputs] (never the raw [VitalsUiState]) so gauge-only or refresh-only state changes
 * never recompose the chart subtree -- this is the guarantee F1/F5 exist to provide.
 */
@Composable
internal fun VitalsTrendSection(
    chartInputs: VitalsChartInputs,
    modifier: Modifier = Modifier,
    chartConfigurations: List<VitalsChartConfiguration> =
        VitalsChartId.entries.mapIndexed { index, chartId -> VitalsChartConfiguration(chartId, true, index) },
    isEditing: Boolean = false,
    onChartHide: (VitalsChartId) -> Unit = {},
    onChartReorder: (List<VitalsChartConfiguration>) -> Unit = {},
    viewport: ChartViewport,
) {
    val chartDataMap =
        VitalsChartId.entries.associateWith { chartId ->
            chartBlockFor(
                chartId = chartId,
                chartInputs = chartInputs,
                viewport = viewport,
            )
        }
    ReorderableChartList(
        chartConfigurations = ChartConfigurationsList(chartConfigurations),
        chartDataMap = ChartDataMap(map = chartDataMap),
        isEditing = isEditing,
        onChartHide = onChartHide,
        onChartReorder = onChartReorder,
        modifier = modifier,
    )
}

// Note: graphicsLayer{} intentionally omitted for performance (F19)
private fun chartBlockFor(
    chartId: VitalsChartId,
    chartInputs: VitalsChartInputs,
    viewport: ChartViewport,
): @Composable (VitalsChartConfiguration) -> Unit =
    { _ ->
        when (chartId) {
            VitalsChartId.HRV_TREND -> HrvTrendChartBlock(chartInputs, viewport)
            VitalsChartId.RHR_TREND -> RhrTrendChartBlock(chartInputs, viewport)
            VitalsChartId.SPO2_TREND -> Spo2TrendChartBlock(chartInputs, viewport)
            VitalsChartId.BODY_TEMP_TREND -> BodyTempTrendChartBlock(chartInputs, viewport)
        }
    }

@Composable
private fun HrvTrendChartBlock(
    chartInputs: VitalsChartInputs,
    viewport: ChartViewport,
) {
    TrendBlock(title = stringResource(R.string.label_hrv_rmssd), isLoading = chartInputs.isLoading) {
        TrendChart(
            data = remember(chartInputs) { chartInputs.hrvTrendData() },
            format = TrendValueFormat(stringResource(CoreUiR.string.unit_ms)),
            viewport = viewport,
            modifier = Modifier.testTag("HrvTrendChart"),
            deltaDirection = DeltaDirection.HIGHER_IS_BETTER,
        )
    }
}

@Composable
private fun RhrTrendChartBlock(
    chartInputs: VitalsChartInputs,
    viewport: ChartViewport,
) {
    TrendBlock(title = stringResource(R.string.label_resting_heart_rate), isLoading = chartInputs.isLoading) {
        TrendChart(
            data = remember(chartInputs) { chartInputs.rhrTrendData() },
            format = TrendValueFormat(stringResource(CoreUiR.string.unit_bpm)),
            viewport = viewport,
            modifier = Modifier.testTag("RestingHeartRateTrendChart"),
            deltaDirection = DeltaDirection.LOWER_IS_BETTER,
        )
    }
}

@Composable
private fun Spo2TrendChartBlock(
    chartInputs: VitalsChartInputs,
    viewport: ChartViewport,
) {
    TrendBlock(title = stringResource(R.string.label_oxygen_saturation), isLoading = chartInputs.isLoading) {
        TrendChart(
            data = remember(chartInputs) { chartInputs.spo2TrendData() },
            format = TrendValueFormat(stringResource(CoreUiR.string.unit_percent)),
            viewport = viewport,
            modifier = Modifier.testTag("OxygenSaturationTrendChart"),
            deltaDirection = DeltaDirection.HIGHER_IS_BETTER,
        )
    }
}

@Composable
private fun BodyTempTrendChartBlock(
    chartInputs: VitalsChartInputs,
    viewport: ChartViewport,
) {
    val unit =
        when (chartInputs.presentation.bodyTempUnitSystem) {
            UnitSystem.IMPERIAL -> CoreUiR.string.unit_fahrenheit
            UnitSystem.METRIC -> CoreUiR.string.unit_celsius
        }
    val calibratingLabel = stringResource(CoreUiR.string.body_temperature_calibrating)
    TrendBlock(title = stringResource(CoreUiR.string.label_body_temperature), isLoading = chartInputs.isLoading) {
        TrendChart(
            data = remember(chartInputs, calibratingLabel) { chartInputs.bodyTempTrendData(calibratingLabel) },
            format = TrendValueFormat(stringResource(unit), decimalPlaces = 1),
            viewport = viewport,
            modifier = Modifier.testTag("BodyTemperatureTrendChart"),
            deltaDirection = DeltaDirection.NEUTRAL,
        )
    }
}

@Composable
private fun TrendBlock(
    title: String,
    isLoading: Boolean,
    chart: @Composable () -> Unit,
) {
    val cardModifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal)
    CardLoader(
        isLoading = isLoading,
        skeleton = { SkeletonCard(modifier = cardModifier, height = CHART_SKELETON_HEIGHT) },
        content = { TrendCard(title = title, modifier = cardModifier, content = chart) },
    )
}
