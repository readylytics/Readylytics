package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.display.MetricFormatter
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.needsAttention
import app.readylytics.health.core.model.domain.model.strainRatioStatus
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.components.AttentionMarks
import app.readylytics.health.core.ui.components.CardTitle
import app.readylytics.health.core.ui.components.ChartHeader
import app.readylytics.health.core.ui.components.ChartLegend
import app.readylytics.health.core.ui.components.ChartPanelTitle
import app.readylytics.health.core.ui.components.ChartViewport
import app.readylytics.health.core.ui.components.EmptyChartPlaceholder
import app.readylytics.health.core.ui.components.HeadlineStatus
import app.readylytics.health.core.ui.components.HeadlineValue
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.TrendMarkStyle
import app.readylytics.health.core.ui.components.TrendPanel
import app.readylytics.health.core.ui.components.TrendPanelAxes
import app.readylytics.health.core.ui.components.TrendSelection
import app.readylytics.health.core.ui.components.TrendSlots
import app.readylytics.health.core.ui.components.TrendValueFormat
import app.readylytics.health.core.ui.components.labelRes
import app.readylytics.health.core.ui.components.legendLabel
import app.readylytics.health.core.ui.components.rememberNormalRangeDecoration
import app.readylytics.health.core.ui.components.rememberSlotNames
import app.readylytics.health.core.ui.components.rememberTrendColumnLayer
import app.readylytics.health.core.ui.components.rememberTrendDateAxis
import app.readylytics.health.core.ui.components.rememberTrendLineLayer
import app.readylytics.health.core.ui.components.rememberTrendModelProducer
import app.readylytics.health.core.ui.components.rememberTrendRange
import app.readylytics.health.core.ui.components.rememberTrendSelection
import app.readylytics.health.core.ui.components.rememberTrendSlots
import app.readylytics.health.core.ui.components.rememberTrendValueAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import app.readylytics.health.core.ui.R as CoreUiR

private val STRAIN_PANEL_HEIGHT = 130.dp
private val TRIMP_PANEL_HEIGHT = 120.dp

private val StrainFormat = TrendValueFormat(unit = "", decimalPlaces = 1)
private val StrainAxisFormatter = CartesianValueFormatter { _, value, _ -> StrainFormat.number(value) }

@Composable
internal fun AcwrChartCard(
    chartData: AcwrChartData,
    onMetricSelected: (TrainingLoadMetric) -> Unit,
    viewport: ChartViewport,
    modifier: Modifier = Modifier,
) {
    NeutralCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.medium)) {
            CardTitle(text = stringResource(R.string.acwr_training_load))
            Spacer(Modifier.height(MaterialTheme.spacing.small))
            TrainingLoadMetricToggle(
                selectedMetric = chartData.selectedMetric,
                onMetricSelected = onMetricSelected,
            )
            Spacer(Modifier.height(MaterialTheme.spacing.medium))
            when (chartData.selectedMetric) {
                TrainingLoadMetric.ACWR -> AcwrChart(chartData, viewport)
                TrainingLoadMetric.TSB -> TsbChart(chartData.tsbPoints, chartData.period, viewport)
            }
        }
    }
}

/**
 * The strain ratio above the daily training impulse it results from. Both panels share their days and
 * their selection, so a peak in the ratio can be traced to the sessions below it.
 */
@Composable
internal fun AcwrChart(
    chartData: AcwrChartData,
    viewport: ChartViewport,
    modifier: Modifier = Modifier,
) {
    val slots = rememberTrendSlots(chartData.period)
    val readings = remember(chartData, slots) { chartData.toReadings(slots) }
    if (readings.isEmpty()) {
        EmptyChartPlaceholder(modifier = modifier)
        return
    }
    val selection = rememberTrendSelection(readings.keys.last(), readings, viewport)
    Column(
        modifier = modifier.testTag("AcwrChart"),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmallMedium),
    ) {
        TrainingLoadHeader(readings, slots, selection)
        // The ratio needs a week of history, so a new user only has the lower panel.
        if (readings.values.any { it.strainRatio != null }) StrainRatioPanel(readings, slots, selection, viewport)
        ChartPanelTitle(
            text = stringResource(R.string.acwr_legend_daily_trimp),
            modifier = Modifier.padding(top = MaterialTheme.spacing.small),
        )
        TrimpPanel(readings, slots, selection, viewport)
    }
}

@Composable
private fun TrainingLoadHeader(
    readings: Map<Int, TrainingLoadReading>,
    slots: TrendSlots,
    selection: TrendSelection,
) {
    val slot = selection.focusedSlot ?: return
    val reading = readings[slot] ?: return
    val isAverage = slots.period.granularity != TrendGranularity.DAILY
    val strainLabel = if (isAverage) R.string.acwr_avg_strain_ratio else R.string.acwr_legend_strain_ratio
    val trimpLabel = if (isAverage) R.string.acwr_avg_trimp else R.string.workout_metric_trimp
    ChartHeader(
        values =
            listOf(
                HeadlineValue(
                    value = MetricFormatter.formatStrain(reading.strainRatio),
                    caption = stringResource(strainLabel),
                ),
                HeadlineValue(
                    value = MetricFormatter.formatTrimp(reading.trimp),
                    caption =
                        stringResource(
                            CoreUiR.string.chart_supporting_text,
                            stringResource(trimpLabel),
                            rememberSlotNames(slots)(slot),
                        ),
                ),
            ),
        supportingText = null,
        status = reading.strainRatio?.strainRatioStatus()?.let { HeadlineStatus(stringResource(it.labelRes()), it) },
    )
}

@Composable
private fun StrainRatioPanel(
    readings: Map<Int, TrainingLoadReading>,
    slots: TrendSlots,
    selection: TrendSelection,
    viewport: ChartViewport,
) {
    val ratios = remember(readings) { readings.valuesBySlot(TrainingLoadReading::strainRatio) }
    val scale = remember(ratios) { strainRatioScale(ratios.values) }
    val band = rememberNormalRangeDecoration(StrainRatioZones, slots)
    // Most days of a hard block are flagged; colouring all of them would bury the day being looked at.
    val markStyle =
        TrendMarkStyle(
            lineColor = MaterialTheme.colorScheme.tertiary,
            marksEachValue = slots.period.marksEachValue,
            attentionMarks = AttentionMarks.FOCUSED_DAY,
        )
    TrendPanel(
        layer =
            rememberTrendLineLayer(
                markStyle = markStyle,
                selection = selection,
                attention = remember(ratios) { ratios.attentionBySlot() },
                range = rememberTrendRange(slots, scale),
            ),
        modelProducer = rememberTrendModelProducer(ratios) { lineModel { series(it.keys, it.values) } },
        axes = TrendPanelAxes(value = rememberTrendValueAxis(scale.ticks, StrainAxisFormatter)),
        selection = selection,
        viewport = viewport,
        height = STRAIN_PANEL_HEIGHT,
        decorations = remember(band) { listOf(band) },
    )
    ChartLegend(
        rangeLabel = StrainRatioZones.basis.legendLabel(StrainRatioOptimalRange, StrainFormat),
        referenceLabel = null,
    )
}

@Composable
private fun TrimpPanel(
    readings: Map<Int, TrainingLoadReading>,
    slots: TrendSlots,
    selection: TrendSelection,
    viewport: ChartViewport,
) {
    // A day without training still needs an entry, so that it can be selected here as well.
    val trimp = remember(readings) { readings.mapValues { (_, reading) -> reading.trimp ?: 0f } }
    val scale = remember(trimp) { trimpScale(trimp.values) }
    TrendPanel(
        layer = rememberTrendColumnLayer(selection, rememberTrendRange(slots, scale)),
        modelProducer = rememberTrendModelProducer(trimp) { columnModel { series(it.keys, it.values) } },
        axes =
            TrendPanelAxes(
                value = rememberTrendValueAxis(scale.ticks),
                date = rememberTrendDateAxis(slots, selection),
            ),
        selection = selection,
        viewport = viewport,
        height = TRIMP_PANEL_HEIGHT,
    )
}

private fun Map<Int, TrainingLoadReading>.valuesBySlot(value: (TrainingLoadReading) -> Float?): Map<Int, Float> =
    mapNotNull { (slot, reading) -> value(reading)?.let { slot to it } }.toMap()

private fun Map<Int, Float>.attentionBySlot(): Map<Int, MetricStatus> =
    mapValues { (_, ratio) -> ratio.strainRatioStatus() }.filterValues(MetricStatus::needsAttention)
