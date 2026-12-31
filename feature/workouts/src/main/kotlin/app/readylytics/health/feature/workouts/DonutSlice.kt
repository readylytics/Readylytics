package app.readylytics.health.feature.workouts

private const val FULL_CIRCLE = 360f
private const val TOP = -90f

internal data class DonutSlice(
    val startAngle: Float,
    val sweepAngle: Float,
)

/**
 * Splits a circle into one slice per entry of [shares], starting at the top. Every slice gives up
 * [gapDegrees] before the rest is shared out, which leaves room for round ends even on tiny slices.
 */
internal fun donutSlices(
    shares: List<Float>,
    gapDegrees: Float,
): List<DonutSlice> {
    val total = shares.sum()
    if (total <= 0f) return emptyList()
    // A single slice is a closed ring.
    val gap = if (shares.size > 1) gapDegrees else 0f
    val available = (FULL_CIRCLE - gap * shares.size).coerceAtLeast(0f)
    var angle = TOP + gap / 2f
    return shares.map { share ->
        val sweep = available * share / total
        DonutSlice(angle, sweep).also { angle += sweep + gap }
    }
}
