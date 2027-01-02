package app.readylytics.health.feature.workouts

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.model.NormalRangeBasis
import app.readylytics.health.core.model.domain.model.StrainRatioZoneBands
import app.readylytics.health.core.model.domain.model.normalRange
import app.readylytics.health.core.ui.components.ChartAxisScale
import app.readylytics.health.core.ui.components.TrendSlots
import app.readylytics.health.core.ui.components.TrendZones
import app.readylytics.health.core.ui.components.roundScale
import app.readylytics.health.core.ui.components.trendAxisScale

private const val LOWEST_TRIMP_AXIS_END = 50.0

internal val StrainRatioZones = TrendZones(NormalRangeBasis.REFERENCE, StrainRatioZoneBands)
internal val StrainRatioOptimalRange = requireNotNull(StrainRatioZoneBands.normalRange(NormalRangeBasis.REFERENCE))

/** The training load of one day, or its average over one period. */
@Immutable
internal data class TrainingLoadReading(
    val trimp: Float?,
    val strainRatio: Float?,
)

/** Every slot with at least one of the two values. */
internal fun AcwrChartData.toReadings(slots: TrendSlots): Map<Int, TrainingLoadReading> {
    val trimp = slots.valuesOf(trimpPoints).associate { it.slot to it.value }
    val strainRatio = slots.valuesOf(ratioPoints).associate { it.slot to it.value }
    return (trimp.keys + strainRatio.keys)
        .sorted()
        .associateWith { slot -> TrainingLoadReading(trimp[slot], strainRatio[slot]) }
}

/** Always shows the optimal range, so every ratio can be seen in relation to it. */
internal fun strainRatioScale(ratios: Collection<Float>): ChartAxisScale =
    trendAxisScale(
        values = ratios.toList(),
        alwaysShown = StrainRatioOptimalRange.lowerBound..StrainRatioOptimalRange.upperBound,
        decimalPlaces = 1,
    )

/** Starts at zero, because columns are compared by their length. Light weeks do not fill the chart. */
internal fun trimpScale(values: Collection<Float>): ChartAxisScale =
    roundScale(0.0, values.maxOrNull()?.toDouble()?.coerceAtLeast(LOWEST_TRIMP_AXIS_END) ?: LOWEST_TRIMP_AXIS_END)
