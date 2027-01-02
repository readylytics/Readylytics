package app.readylytics.health.feature.sleep

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class SleepTrendClockTest {
    private val scoringZone = ZoneId.of("Pacific/Kiritimati")
    private val clock =
        SleepTrendClock(
            zoneId = scoringZone,
            exact = DateTimeFormatter.ofPattern("HH:mm", Locale.US),
            fullHour = DateTimeFormatter.ofPattern("h a", Locale.US),
        )

    @Test
    fun `instants are shown in the scoring zone`() {
        val bedtime =
            LocalDateTime
                .of(2026, 8, 1, 23, 15)
                .atZone(scoringZone)
                .toInstant()
                .toEpochMilli()

        assertEquals("23:15", clock.timeOf(bedtime))
    }

    @Test
    fun `hours after noon cross midnight`() {
        assertEquals("23:15", clock.timeAfterNoon(11.25f))
        assertEquals("00:00", clock.timeAfterNoon(12f))
        assertEquals("07:02", clock.timeAfterNoon(19.0333f))
        assertEquals("3 AM", clock.hourAfterNoon(15.0))
    }
}
