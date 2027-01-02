package app.readylytics.health.feature.vitals.bloodpressure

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
import app.readylytics.health.core.model.domain.model.toMetricStatus
import app.readylytics.health.core.model.domain.service.HealthMetricsService.Companion.BP_NORMAL_DIA
import app.readylytics.health.core.model.domain.service.HealthMetricsService.Companion.BP_NORMAL_SYS
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.components.ChartAxisScale
import app.readylytics.health.core.ui.components.ChartHeader
import app.readylytics.health.core.ui.components.ChartLegend
import app.readylytics.health.core.ui.components.ChartViewport
import app.readylytics.health.core.ui.components.EmptyChartPlaceholder
import app.readylytics.health.core.ui.components.HeadlineStatus
import app.readylytics.health.core.ui.components.HeadlineValue
import app.readylytics.health.core.ui.components.RangeLabel
import app.readylytics.health.core.ui.components.TrendPanel
import app.readylytics.health.core.ui.components.TrendPanelAxes
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.TrendSelection
import app.readylytics.health.core.ui.components.TrendSlots
import app.readylytics.health.core.ui.components.exactScale
import app.readylytics.health.core.ui.components.rememberRangeCapsuleLayer
import app.readylytics.health.core.ui.components.rememberRangeLabels
import app.readylytics.health.core.ui.components.rememberReferenceLines
import app.readylytics.health.core.ui.components.rememberSlotNames
import app.readylytics.health.core.ui.components.rememberTrendDateAxis
import app.readylytics.health.core.ui.components.rememberTrendModelProducer
import app.readylytics.health.core.ui.components.rememberTrendRange
import app.readylytics.health.core.ui.components.rememberTrendSelection
import app.readylytics.health.core.ui.components.rememberTrendSlots
import app.readylytics.health.core.ui.components.rememberTrendValueAxis
import app.readylytics.health.feature.vitals.R
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration
import app.readylytics.health.core.ui.R as CoreUiR

private val CHART_HEIGHT = 220.dp

/** Free space above and below the capsules, as a share of their extent, for the values written there. */
private const val LABEL_ROOM = 0.15

private val NormalLimits = listOf(BP_NORMAL_DIA.toFloat(), BP_NORMAL_SYS.toFloat())

/** Blood pressure as one capsule per day, reaching from the diastolic to the systolic value. */
@Composable
internal fun BloodPressureRangeChart(
    readings: List<BloodPressureReading>,
    period: TrendPeriod,
    viewport: ChartViewport,
    modifier: Modifier = Modifier,
) {
    val slots = rememberTrendSlots(period)
    val bySlot =
        remember(readings, slots) {
            readings.mapNotNull { reading -> slots.slotOf(reading.dayOffset)?.let { it to reading } }.toMap()
        }
    if (bySlot.isEmpty()) {
        EmptyChartPlaceholder(modifier = modifier)
        return
    }
    val selection = rememberTrendSelection(bySlot.keys.max(), readings, viewport)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmallMedium),
    ) {
        BloodPressureHeader(bySlot, slots, selection)
        BloodPressurePlot(bySlot, slots, selection, viewport)
        ChartLegend(
            rangeLabel = null,
            referenceLabel = stringResource(R.string.bp_legend_normal_limits, BP_NORMAL_SYS, BP_NORMAL_DIA),
        )
    }
}

@Composable
private fun BloodPressureHeader(
    readings: Map<Int, BloodPressureReading>,
    slots: TrendSlots,
    selection: TrendSelection,
) {
    val slot = selection.focusedSlot ?: return
    val reading = readings[slot] ?: return
    val period = slots.period
    val date = rememberSlotNames(slots)(slot)
    val measuredDays = stringResource(R.string.bp_measured_days, readings.size, period.days)
    ChartHeader(
        values =
            listOf(
                HeadlineValue(
                    value = stringResource(R.string.bp_value_format, reading.systolic, reading.diastolic),
                    unit = stringResource(CoreUiR.string.unit_mmHg),
                ),
            ),
        supportingText =
            if (period.granularity == TrendGranularity.DAILY) {
                stringResource(CoreUiR.string.chart_supporting_text, date, measuredDays)
            } else {
                date
            },
        status =
            HeadlineStatus(
                label = stringResource(bloodPressureStatusLabelRes(reading.status)),
                status = reading.status.toMetricStatus(),
            ),
    )
}

@Composable
private fun BloodPressurePlot(
    readings: Map<Int, BloodPressureReading>,
    slots: TrendSlots,
    selection: TrendSelection,
    viewport: ChartViewport,
) {
    val scale = remember(readings) { bloodPressureScale(readings.values) }
    TrendPanel(
        layer =
            rememberRangeCapsuleLayer(
                selection = selection,
                range = rememberTrendRange(slots, scale),
                attention = remember(readings) { readings.attentionBySlot() },
            ),
        modelProducer =
            rememberTrendModelProducer(readings) {
                columnModel {
                    series(it.keys, it.values.map(BloodPressureReading::diastolic))
                    series(it.keys, it.values.map { reading -> reading.systolic - reading.diastolic })
                }
            },
        axes =
            TrendPanelAxes(
                value = rememberTrendValueAxis(scale.ticks),
                date = rememberTrendDateAxis(slots, selection),
            ),
        selection = selection,
        viewport = viewport,
        height = CHART_HEIGHT,
        decorations = bloodPressureDecorations(readings, slots.period),
    )
}

@Composable
private fun bloodPressureDecorations(
    readings: Map<Int, BloodPressureReading>,
    period: TrendPeriod,
): List<Decoration> {
    val limits = rememberReferenceLines(NormalLimits)
    val labels =
        rememberRangeLabels(
            remember(readings, period) { if (period.marksEachValue) readings.toLabels() else emptyList() },
        )
    return remember(limits, labels) { listOf(limits, labels) }
}

private fun Map<Int, BloodPressureReading>.toLabels(): List<RangeLabel> =
    map { (slot, reading) ->
        RangeLabel(
            slot = slot,
            top = RangeLabel.SlotText(reading.systolic.toFloat(), reading.systolic.toString()),
            bottom = RangeLabel.SlotText(reading.diastolic.toFloat(), reading.diastolic.toString()),
        )
    }

private fun Map<Int, BloodPressureReading>.attentionBySlot(): Map<Int, MetricStatus> =
    mapValues { (_, reading) -> reading.status.toMetricStatus() }

/** Always shows both normal limits, so every reading can be seen in relation to them. */
internal fun bloodPressureScale(readings: Collection<BloodPressureReading>): ChartAxisScale {
    val lowest = minOf(readings.minOf(BloodPressureReading::diastolic), BP_NORMAL_DIA)
    val highest = maxOf(readings.maxOf(BloodPressureReading::systolic), BP_NORMAL_SYS)
    val room = (highest - lowest) * LABEL_ROOM
    return exactScale(lowest - room, highest + room)
}
