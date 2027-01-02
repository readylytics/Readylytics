package app.readylytics.health.core.model.domain.model

import java.math.BigDecimal
import java.math.RoundingMode

/** Decides which zone of a metric counts as its normal range. */
enum class NormalRangeBasis(
    val zone: HealthZone,
) {
    /** Around the person's own baseline (HRV, resting heart rate). Values on its good side are optimal. */
    PERSONAL_BASELINE(HealthZone.NEUTRAL),

    /** A reference that is the same for everyone with this profile (oxygen saturation, BMI). */
    REFERENCE(HealthZone.OPTIMAL),
}

enum class RangePosition { BELOW, WITHIN, ABOVE }

/** The outermost values of a range that can be shown at a given precision. An open end is null. */
data class DisplayBounds(
    val lowest: BigDecimal?,
    val highest: BigDecimal?,
)

fun ZoneBand.positionOf(value: Float): RangePosition {
    val exact = value.asCanonicalDouble()
    return when {
        exact < lowerBound || (exact == lowerBound && !includesMinimum) -> RangePosition.BELOW
        exact > upperBound || (exact == upperBound && !includesMaximum) -> RangePosition.ABOVE
        else -> RangePosition.WITHIN
    }
}

fun List<ZoneBand>.zoneOf(value: Float): HealthZone? =
    firstOrNull { it.positionOf(value) == RangePosition.WITHIN }?.zone

/** The normal range for [basis], joined into one band when several neighbouring bands share its zone. */
fun List<ZoneBand>.normalRange(basis: NormalRangeBasis): ZoneBand? {
    val matching = filter { it.zone == basis.zone }
    val lowest = matching.minByOrNull(ZoneBand::lowerBound) ?: return null
    val highest = matching.maxBy(ZoneBand::upperBound)
    return lowest.copy(upperBound = highest.upperBound, includesMaximum = highest.includesMaximum)
}

/** Rounds towards the inside of the band, so a value shown as a bound is always part of the band. */
fun ZoneBand.displayBounds(decimalPlaces: Int): DisplayBounds =
    DisplayBounds(
        lowest = roundInwards(lowerBound, includesMinimum, decimalPlaces, RoundingMode.CEILING),
        highest = roundInwards(upperBound, includesMaximum, decimalPlaces, RoundingMode.FLOOR),
    )

private fun roundInwards(
    bound: Double,
    isIncluded: Boolean,
    decimalPlaces: Int,
    inwards: RoundingMode,
): BigDecimal? {
    if (!bound.isFinite()) return null
    val exact = BigDecimal.valueOf(bound)
    val rounded = exact.setScale(decimalPlaces, inwards)
    val step = BigDecimal.ONE.movePointLeft(decimalPlaces)
    return when {
        isIncluded || rounded.compareTo(exact) != 0 -> rounded
        inwards == RoundingMode.CEILING -> rounded + step
        else -> rounded - step
    }
}

fun HealthZone.toMetricStatus(): MetricStatus =
    when (this) {
        HealthZone.OPTIMAL -> MetricStatus.OPTIMAL
        HealthZone.NEUTRAL -> MetricStatus.NEUTRAL
        HealthZone.WARNING -> MetricStatus.WARNING
        HealthZone.CRITICAL -> MetricStatus.POOR
    }

/** Whether this status is one to point out, as opposed to normal, good or unknown. */
val MetricStatus.needsAttention: Boolean
    get() = this == MetricStatus.WARNING || this == MetricStatus.POOR
