package app.readylytics.health.core.ui.components

import app.readylytics.health.core.ui.common.DateFormatUtils
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Memoizes x-axis day labels for a chart whose x-domain is day offsets from [rangeStartMs].
 *
 * Safe to cache without bounds: the horizontal item placer only ever emits day offsets in
 * 0..rangeDays-1 (<= ~180 entries), Vico measures and draws on a single thread, and the cache
 * instance lives and dies with the caller's remember(rangeStartMs) scope, so a range change
 * discards it. Output is byte-identical to formatting on every call -- non-integral values
 * already truncate through toLong().
 *
 * Zone and locale are captured once, for the lifetime of the caller's remember(rangeStartMs)
 * scope, because rangeStartMs and the plotted day offsets are computed upstream in that zone.
 */
internal class DayOffsetLabelCache(
    rangeStartMs: Long,
    zone: ZoneId,
    locale: Locale = Locale.getDefault(),
    pattern: String = DateFormatUtils.DATE_FORMAT_SHORT,
) {
    private val baseDate = Instant.ofEpochMilli(rangeStartMs).atZone(zone).toLocalDate()
    private val formatter = DateTimeFormatter.ofPattern(pattern, locale)
    private val cache = HashMap<Long, String>()

    fun label(value: Double): String {
        val offset = value.toLong()
        return cache.getOrPut(offset) { baseDate.plusDays(offset).format(formatter) }
    }
}
