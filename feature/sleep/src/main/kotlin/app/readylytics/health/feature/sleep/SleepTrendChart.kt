package app.readylytics.health.feature.sleep

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepTrendDay
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepTrendNap
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.DateFormatUtils
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.SkeletonCard
import app.readylytics.health.core.ui.common.TrendGranularity
import app.readylytics.health.core.ui.components.ChartHeader
import app.readylytics.health.core.ui.components.ChartPanelTitle
import app.readylytics.health.core.ui.components.ChartViewport
import app.readylytics.health.core.ui.components.EmptyChartPlaceholder
import app.readylytics.health.core.ui.components.HeadlineValue
import app.readylytics.health.core.ui.components.TrendCard
import app.readylytics.health.core.ui.components.TrendMarkStyle
import app.readylytics.health.core.ui.components.TrendPanel
import app.readylytics.health.core.ui.components.TrendPanelAxes
import app.readylytics.health.core.ui.components.TrendPeriod
import app.readylytics.health.core.ui.components.TrendSelection
import app.readylytics.health.core.ui.components.TrendSlots
import app.readylytics.health.core.ui.components.rememberRangeCapsuleLayer
import app.readylytics.health.core.ui.components.rememberSlotNames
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
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import app.readylytics.health.core.ui.R as CoreUiR

private val WINDOW_PANEL_HEIGHT = 150.dp
private val DURATION_PANEL_HEIGHT = 120.dp
private const val MINUTES_PER_HOUR = 60

/** The nights shown by the sleep trend chart. [trendDays] has one entry per day, whatever the range. */
@Immutable
data class SleepTrendChartData(
    val period: TrendPeriod,
    val startOffsetPoints: List<DailyDataPoint>,
    val durationSpanPoints: List<DailyDataPoint>,
    val actualDurationPoints: List<DailyDataPoint>,
    val trendDays: List<SleepTrendDay>,
    val scoringZoneId: ZoneId,
)

@Composable
fun SleepTrendCard(
    chartData: SleepTrendChartData,
    viewport: ChartViewport,
    modifier: Modifier = Modifier,
    actualDurationSummary: PeriodAverageSummary? = null,
) {
    TrendCard(title = stringResource(R.string.sleep_trend_title), modifier = modifier) {
        Column {
            SleepTrendChart(chartData, viewport)
            if (actualDurationSummary != null) {
                Spacer(Modifier.height(MaterialTheme.spacing.small))
                SleepTrendSummaryRow(actualDurationSummary)
            }
        }
    }
}

/**
 * When someone slept, above how long they were asleep. Both panels share their days and their selection,
 * so a short night can be traced to a late evening or an early morning.
 */
@Composable
internal fun SleepTrendChart(
    chartData: SleepTrendChartData,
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
    val clock = rememberSleepTrendClock(chartData.scoringZoneId)
    Column(
        modifier = modifier.testTag("SleepTrendChart"),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.extraSmallMedium),
    ) {
        SleepTrendHeader(chartData, readings, slots, selection, clock)
        ChartPanelTitle(
            text = stringResource(R.string.sleep_trend_legend_window),
            modifier = Modifier.padding(top = MaterialTheme.spacing.small),
        )
        SleepWindowPanel(readings, slots, selection, viewport, clock)
        ChartPanelTitle(
            text = stringResource(R.string.sleep_trend_time_asleep),
            modifier = Modifier.padding(top = MaterialTheme.spacing.small),
        )
        SleepDurationPanel(readings, slots, selection, viewport)
    }
}

@Composable
private fun SleepTrendHeader(
    chartData: SleepTrendChartData,
    readings: Map<Int, SleepTrendReading>,
    slots: TrendSlots,
    selection: TrendSelection,
    clock: SleepTrendClock,
) {
    val slot = selection.focusedSlot ?: return
    val reading = readings[slot] ?: return
    val isSingleNight = slots.period.granularity == TrendGranularity.DAILY
    val night = chartData.trendDays.getOrNull(reading.dayOffset).takeIf { isSingleNight }
    val asleepAt = night?.coreStartTimeMs?.let(clock::timeOf) ?: clock.timeAfterNoon(reading.asleepAt)
    val awakeAt = night?.coreEndTimeMs?.let(clock::timeOf) ?: clock.timeAfterNoon(reading.awakeAt)
    val date = rememberSlotNames(slots)(slot)
    val naps = night?.naps.orEmpty().map { it.description(clock) }
    ChartHeader(
        values =
            listOf(
                HeadlineValue(
                    value = DateFormatUtils.formatSleepDuration((reading.hoursAsleep * MINUTES_PER_HOUR).roundToInt()),
                    unit = stringResource(R.string.sleep_trend_window_format, asleepAt, awakeAt),
                ),
            ),
        supportingText =
            naps.fold(date) { text, nap -> stringResource(CoreUiR.string.chart_supporting_text, text, nap) },
    )
}

@Composable
private fun SleepTrendNap.description(clock: SleepTrendClock): String =
    stringResource(
        R.string.sleep_trend_nap_format,
        clock.timeOf(startTimeMs),
        clock.timeOf(endTimeMs),
        DateFormatUtils.formatSleepDuration(durationMinutes),
    )

@Composable
private fun SleepWindowPanel(
    readings: Map<Int, SleepTrendReading>,
    slots: TrendSlots,
    selection: TrendSelection,
    viewport: ChartViewport,
    clock: SleepTrendClock,
) {
    val scale = remember(readings) { sleepWindowScale(readings.values) }
    val clockFormatter =
        remember(clock) { CartesianValueFormatter { _, value, _ -> clock.hourAfterNoon(value) } }
    TrendPanel(
        layer = rememberRangeCapsuleLayer(selection, rememberTrendRange(slots, scale)),
        modelProducer =
            rememberTrendModelProducer(readings) {
                columnModel {
                    series(it.keys, it.values.map(SleepTrendReading::asleepAt))
                    series(it.keys, it.values.map(SleepTrendReading::windowHours))
                }
            },
        axes = TrendPanelAxes(value = rememberTrendValueAxis(scale.ticks, clockFormatter)),
        selection = selection,
        viewport = viewport,
        height = WINDOW_PANEL_HEIGHT,
    )
}

@Composable
private fun SleepDurationPanel(
    readings: Map<Int, SleepTrendReading>,
    slots: TrendSlots,
    selection: TrendSelection,
    viewport: ChartViewport,
) {
    val scale = remember(readings) { sleepDurationScale(readings.values) }
    val hoursFormat = stringResource(CoreUiR.string.sleep_duration_hours_only)
    val hoursFormatter =
        remember(hoursFormat) {
            CartesianValueFormatter { _, value, _ ->
                String.format(Locale.getDefault(), hoursFormat, value.roundToInt())
            }
        }
    TrendPanel(
        layer =
            rememberTrendLineLayer(
                markStyle = TrendMarkStyle(MaterialTheme.colorScheme.tertiary, slots.period.marksEachValue),
                selection = selection,
                attention = emptyMap(),
                range = rememberTrendRange(slots, scale),
            ),
        modelProducer =
            rememberTrendModelProducer(readings) {
                lineModel { series(it.keys, it.values.map(SleepTrendReading::hoursAsleep)) }
            },
        axes =
            TrendPanelAxes(
                value = rememberTrendValueAxis(scale.ticks, hoursFormatter),
                date = rememberTrendDateAxis(slots, selection),
            ),
        selection = selection,
        viewport = viewport,
        height = DURATION_PANEL_HEIGHT,
    )
}

@Composable
fun SleepTrendSkeleton(modifier: Modifier = Modifier) {
    SkeletonCard(height = 420.dp, modifier = modifier.fillMaxWidth())
}
