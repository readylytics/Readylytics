package app.readylytics.health.feature.sleep

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

private const val MINUTES_PER_HOUR = 60

/** Writes times of day the way the device does, with 12 or 24 hours. */
internal class SleepTrendClock(
    private val zoneId: ZoneId,
    private val exact: DateTimeFormatter,
    private val fullHour: DateTimeFormatter,
) {
    fun timeOf(epochMs: Long): String = exact.format(Instant.ofEpochMilli(epochMs).atZone(zoneId))

    fun timeAfterNoon(hours: Float): String = exact.format(afterNoon(hours.toDouble()))

    /** Short enough for an axis. */
    fun hourAfterNoon(hours: Double): String = fullHour.format(afterNoon(hours))

    private fun afterNoon(hours: Double): LocalTime =
        LocalTime.NOON.plusMinutes((hours * MINUTES_PER_HOUR).roundToLong())
}

@Composable
internal fun rememberSleepTrendClock(zoneId: ZoneId): SleepTrendClock {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(context, locale, zoneId) { sleepTrendClock(context, locale, zoneId) }
}

private fun sleepTrendClock(
    context: Context,
    locale: Locale,
    zoneId: ZoneId,
): SleepTrendClock {
    fun formatter(skeleton: String) =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    return if (DateFormat.is24HourFormat(context)) {
        SleepTrendClock(zoneId, exact = formatter("Hm"), fullHour = formatter("Hm"))
    } else {
        SleepTrendClock(zoneId, exact = formatter("hm"), fullHour = formatter("h"))
    }
}
