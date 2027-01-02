package app.readylytics.health.core.model.domain.date

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ScoringZoneClockTest {
    private val source = Clock.fixed(Instant.parse("2026-06-01T20:00:00Z"), ZoneOffset.UTC)
    private val clock = ScoringZoneClock(source)

    @Test
    fun `today follows the saved zone and time does not change`() {
        assertEquals(LocalDate.of(2026, 6, 1), LocalDate.now(clock))

        clock.useZone(ZoneId.of("Asia/Tokyo"))

        assertEquals(LocalDate.of(2026, 6, 2), LocalDate.now(clock))
        assertEquals(source.millis(), clock.millis())
    }

    @Test
    fun `an explicit zone is not replaced`() {
        val utc = clock.withZone(ZoneOffset.UTC)

        clock.useZone(ZoneId.of("Asia/Tokyo"))

        assertEquals(ZoneOffset.UTC, utc.zone)
    }
}
