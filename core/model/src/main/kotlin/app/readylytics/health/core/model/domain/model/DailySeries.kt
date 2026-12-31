package app.readylytics.health.core.model.domain.model

import java.time.LocalDate

/**
 * One metric over consecutive days, oldest first; the last entry belongs to [endDate]. Null marks a
 * day without data.
 *
 * @property reference personal baseline or goal per day, aligned with [values].
 */
data class DailySeries(
    val endDate: LocalDate,
    val values: List<Float?>,
    val reference: List<Float?>,
) {
    /** The same series with the value of [endDate] replaced, for a value that is newer than the stored one. */
    fun withLastValue(value: Float?): DailySeries = copy(values = values.dropLast(1) + value)
}
