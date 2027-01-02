package app.readylytics.health.core.ui.components

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round

/** Vertical extent of a chart and the values labelled on its axis. */
data class ChartAxisScale(
    val min: Double,
    val max: Double,
    val ticks: List<Double>,
)

private const val MAX_TICKS = 4
private const val MIN_RELATIVE_SPAN = 0.1

/** Free space above and below the values, as a share of their extent. Fits the largest mark. */
private const val MARK_ROOM = 0.12
private const val ROUNDING_TOLERANCE = 1e-9
private const val ROUNDING_PRECISION = 1e9
private val NICE_FACTORS = listOf(1.0, 2.0, 2.5, 5.0)

/**
 * Scale for the values of a trend line, with free space around them so no mark is cut off.
 *
 * [companions] (baseline, range bounds) widen the scale only when they are close enough not to flatten
 * the values. The scale always covers a tenth of the values' size, or [typicalSpread] where that is
 * smaller, so noise does not look like a trend.
 */
fun trendAxisScale(
    values: List<Float>,
    companions: List<Double> = emptyList(),
    alwaysShown: ClosedFloatingPointRange<Double>? = null,
    typicalSpread: Double? = null,
    decimalPlaces: Int = 0,
): ChartAxisScale {
    val required = values.map(Float::toDouble) + listOfNotNull(alwaysShown?.start, alwaysShown?.endInclusive)
    val lowest = required.minOrNull() ?: 0.0
    val highest = required.maxOrNull() ?: 1.0
    val relativeSpan = abs(lowest + highest) / 2 * MIN_RELATIVE_SPAN
    val minSpan = minOf(relativeSpan, typicalSpread ?: relativeSpan).coerceAtLeast(10.0.pow(-decimalPlaces))
    val reach = max(highest - lowest, minSpan)
    val covered = companions.filter { it in (lowest - reach)..(highest + reach) } + lowest + highest
    val missing = ((minSpan - (covered.max() - covered.min())) / 2).coerceAtLeast(0.0)
    val room = (covered.max() - covered.min() + 2 * missing) * MARK_ROOM
    return exactScale(covered.min() - missing - room, covered.max() + missing + room, decimalPlaces)
}

/** The tightest scale around [lowest]..[highest] whose ends and ticks are multiples of a round step. */
fun roundScale(
    lowest: Double,
    highest: Double,
    decimalPlaces: Int = 0,
): ChartAxisScale =
    niceSteps(highest - lowest, decimalPlaces)
        .map { step ->
            val first = floor(lowest / step + ROUNDING_TOLERANCE)
            val last = max(ceil(highest / step - ROUNDING_TOLERANCE), first + 1)
            multiplesOf(step, first, last)
        }.first { it.size <= MAX_TICKS }
        .let { ticks -> ChartAxisScale(ticks.first(), ticks.last(), ticks) }

/** Exactly [lowest]..[highest], with round ticks inside. For charts that bring their own free space. */
fun exactScale(
    lowest: Double,
    highest: Double,
    decimalPlaces: Int = 0,
): ChartAxisScale = exactScale(lowest, highest, niceSteps(highest - lowest, decimalPlaces))

/** Exactly [lowest]..[highest], with ticks at multiples of the finest of [tickSteps] that is not too dense. */
fun exactScale(
    lowest: Double,
    highest: Double,
    tickSteps: Sequence<Double>,
): ChartAxisScale =
    tickSteps
        .map { step ->
            val first = ceil(lowest / step - ROUNDING_TOLERANCE)
            val last = floor(highest / step + ROUNDING_TOLERANCE)
            multiplesOf(step, first, last)
        }.first { it.size <= MAX_TICKS }
        .let { ticks -> ChartAxisScale(lowest, highest, ticks) }

private fun multiplesOf(
    step: Double,
    first: Double,
    last: Double,
): List<Double> = (first.toLong()..last.toLong()).map { cleaned(it * step) }

/** Ascending round steps from about the finest that could do, none finer than the labels can show. */
private fun niceSteps(
    span: Double,
    decimalPlaces: Int,
): Sequence<Double> {
    val finestStep = 10.0.pow(-decimalPlaces)
    val smallestStep = max(span / MAX_TICKS / 2, finestStep)
    return generateSequence(10.0.pow(floor(log10(smallestStep)))) { it * 10 }
        .flatMap { magnitude -> NICE_FACTORS.map { it * magnitude } }
        .filter { it >= smallestStep * (1 - ROUNDING_TOLERANCE) && isMultipleOf(it, finestStep) }
}

private fun isMultipleOf(
    step: Double,
    finestStep: Double,
): Boolean = abs(step / finestStep - round(step / finestStep)) < ROUNDING_TOLERANCE

/** Removes the error of repeated binary fractions, e.g. 36.300000000000004. */
private fun cleaned(value: Double): Double = round(value * ROUNDING_PRECISION) / ROUNDING_PRECISION
