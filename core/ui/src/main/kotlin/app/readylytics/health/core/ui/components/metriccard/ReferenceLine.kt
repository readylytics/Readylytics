package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.ui.geometry.Offset

/**
 * Points of the dashed reference line: one per day with a reference, carried flat to both edges.
 * Days without one are bridged, since a baseline does not stop existing for a day.
 *
 * @param x horizontal position of a day, by index.
 * @param y vertical position of a value.
 */
internal fun referencePoints(
    reference: List<Float?>,
    width: Float,
    x: (Int) -> Float,
    y: (Float) -> Float,
): List<Offset> {
    val days = reference.mapIndexedNotNull { index, value -> value?.let { Offset(x(index), y(it)) } }
    if (days.isEmpty()) return emptyList()
    return listOf(Offset(0f, days.first().y)) + days + Offset(width, days.last().y)
}
