package app.readylytics.health.core.ui.components

internal val METRIC_BAR_TICK_FRACTIONS: List<Float> = listOf(0.2f, 0.4f, 0.6f, 0.8f)

internal fun visibleTickFractions(
    progress: Float,
    capCoverageFraction: Float = 0f,
): List<Float> = METRIC_BAR_TICK_FRACTIONS.filter { it > progress + capCoverageFraction }

// The fill's round cap overhangs `strokeWidth / 2` past its center, so its center must be clamped
// to `[strokeWidth/2, width - strokeWidth/2]`: otherwise at 100% the cap overshoots the track end.
internal fun fillEndCenterX(
    progress: Float,
    width: Float,
    strokeWidth: Float,
): Float {
    val half = strokeWidth / 2f
    return (width * progress).coerceIn(half, (width - half).coerceAtLeast(half))
}

internal fun trackStartCenterX(
    progress: Float,
    width: Float,
    strokeWidth: Float,
    gap: Float,
): Float = if (progress > 0f) fillEndCenterX(progress, width, strokeWidth) + strokeWidth + gap else strokeWidth / 2f

// Shared geometry primitive: the fraction of a track's total length/sweep that a round stroke cap
// overhangs past its center (strokeWidth / 2 of it). Used by M3MetricBar's linear track and
// M3MetricGauge's angular arc so both hide ticks that would otherwise render on top of the fill.
internal fun roundCapOverhangFraction(
    strokeWidth: Float,
    totalLength: Float,
): Float = if (strokeWidth > 0f && totalLength > 0f) (strokeWidth / 2f) / totalLength else 0f

// Fraction of the bar width the fill's round cap overhangs past its center. Zero progress or a
// zero-width canvas (early/collapsing composition frame) must yield 0f, never Infinity.
internal fun capCoverageFraction(
    progress: Float,
    width: Float,
    strokeWidth: Float,
): Float = if (progress > 0f) roundCapOverhangFraction(strokeWidth, width) else 0f
