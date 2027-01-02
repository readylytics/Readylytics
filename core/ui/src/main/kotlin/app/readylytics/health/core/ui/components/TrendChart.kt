package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.RangePosition
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.common.DeltaDirection
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration

private val CHART_HEIGHT = 180.dp

/**
 * One metric over time: the value in focus with its judgement, the trend line in front of the metric's
 * normal range, and a legend. Long-pressing the chart moves the focus to another day.
 */
@Composable
fun TrendChart(
    data: TrendChartData,
    format: TrendValueFormat,
    viewport: ChartViewport,
    modifier: Modifier = Modifier,
    deltaDirection: DeltaDirection = DeltaDirection.HIGHER_IS_BETTER,
    attentionMarks: AttentionMarks = AttentionMarks.EVERY_DAY,
) {
    val slots = rememberTrendSlots(data.period)
    val readings = remember(data, slots) { data.toReadings(slots) }
    if (readings.all.isEmpty()) {
        EmptyChartPlaceholder(modifier = modifier)
        return
    }
    val selection = rememberTrendSelection(readings.latestSlot, data, viewport)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmallMedium),
    ) {
        TrendHeader(data, slots, readings, selection, format)
        TrendPlot(data, slots, readings, selection, viewport, format, attentionMarks)
        TrendLegend(data, readings, selection, format)
        if (data.summary != null) {
            PeriodAverageSummaryRow(
                summary = data.summary,
                unit = format.unit,
                decimalPlaces = format.decimalPlaces,
                direction = deltaDirection,
            )
        }
    }
}

@Composable
private fun TrendHeader(
    data: TrendChartData,
    slots: TrendSlots,
    readings: TrendReadings,
    selection: TrendSelection,
    format: TrendValueFormat,
) {
    val reading = readings.at(selection.focusedSlot) ?: return
    val date = rememberSlotNames(slots)(reading.slot)
    val difference =
        reading.reference?.let { reference ->
            stringResource(
                requireNotNull(data.reference).kind.deltaRes,
                format.signedDifference(reading.value, reference),
                format.number(reference),
            )
        }
    ChartHeader(
        values = listOf(HeadlineValue(format.number(reading.value), format.unit)),
        supportingText = difference?.let { stringResource(R.string.chart_supporting_text, date, it) } ?: date,
        status =
            reading.status?.let { status ->
                val ownName = format.levelNameRes?.let { stringResource(it(reading.value)) }
                HeadlineStatus(ownName ?: reading.statusLabel(data.zones?.basis, status), status)
            },
    )
}

/** Around a personal baseline the side matters; against a general reference the level does. */
@Composable
private fun TrendReading.statusLabel(
    basis: NormalRangeBasis?,
    status: MetricStatus,
): String {
    val isPersonal = basis == NormalRangeBasis.PERSONAL_BASELINE && status != MetricStatus.OPTIMAL
    return when (rangePosition.takeIf { isPersonal }) {
        RangePosition.BELOW -> stringResource(R.string.chart_status_below_range)
        RangePosition.WITHIN -> stringResource(R.string.chart_status_in_range)
        RangePosition.ABOVE -> stringResource(R.string.chart_status_above_range)
        null -> stringResource(status.labelRes())
    }
}

@Composable
private fun TrendPlot(
    data: TrendChartData,
    slots: TrendSlots,
    readings: TrendReadings,
    selection: TrendSelection,
    viewport: ChartViewport,
    format: TrendValueFormat,
    attentionMarks: AttentionMarks,
) {
    val scale = remember(data, readings, format) { data.axisScale(readings, format.decimalPlaces) }
    val markStyle = TrendMarkStyle(MaterialTheme.colorScheme.primary, data.period.marksEachValue, attentionMarks)
    TrendPanel(
        layer = rememberTrendLineLayer(markStyle, selection, readings.attention, rememberTrendRange(slots, scale)),
        modelProducer =
            rememberTrendModelProducer(readings) {
                lineModel { series(it.all.map(TrendReading::slot), it.all.map(TrendReading::value)) }
            },
        axes =
            TrendPanelAxes(
                value =
                    rememberTrendValueAxis(
                        ticks = scale.ticks,
                        valueFormatter =
                            remember(format) { CartesianValueFormatter { _, value, _ -> format.number(value) } },
                    ),
                date = rememberTrendDateAxis(slots, selection),
            ),
        selection = selection,
        viewport = viewport,
        height = CHART_HEIGHT,
        decorations = trendDecorations(data, slots),
    )
}

@Composable
private fun trendDecorations(
    data: TrendChartData,
    slots: TrendSlots,
): List<Decoration> {
    val band = data.zones?.let { rememberNormalRangeDecoration(it, slots) }
    val reference = data.reference
    val line =
        when {
            reference == null -> null
            reference.perPeriod.isNotEmpty() ->
                rememberMovingReferenceLine(remember(reference, slots) { slots.valuesOf(reference.perPeriod) })
            else -> rememberReferenceLines(remember(reference) { listOfNotNull(reference.value) })
        }
    return remember(band, line) { listOfNotNull(band, line) }
}

@Composable
private fun TrendLegend(
    data: TrendChartData,
    readings: TrendReadings,
    selection: TrendSelection,
    format: TrendValueFormat,
) {
    ChartLegend(
        rangeLabel = data.zones?.basis?.legendLabel(readings.at(selection.focusedSlot)?.normalRange, format),
        referenceLabel = data.reference?.legendLabel(),
    )
}

@Composable
private fun TrendReference.legendLabel(): String? {
    val label = stringResource(kind.labelRes)
    return when {
        value != null || perPeriod.isNotEmpty() -> label
        unavailableLabel != null -> stringResource(R.string.chart_legend_unavailable, label, unavailableLabel)
        else -> null
    }
}
