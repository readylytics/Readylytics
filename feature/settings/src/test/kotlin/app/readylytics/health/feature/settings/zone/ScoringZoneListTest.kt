package app.readylytics.health.feature.settings.zone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class ScoringZoneListTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    @Test
    fun `pinned zones come first and appear once`() {
        val zones = selectableZones(listOf(berlin, berlin))

        assertEquals(berlin, zones.first())
        assertEquals(1, zones.count { it == berlin })
        assertTrue(ZoneId.of("America/New_York") in zones)
        assertFalse(zones.any { it.id.startsWith("Etc/") })
    }

    @Test
    fun `search ignores case and the underscore in names`() {
        val zones = selectableZones(emptyList())

        assertEquals(listOf(ZoneId.of("America/New_York")), zones.matching("new YORK"))
        assertEquals(zones, zones.matching("  "))
    }

    @Test
    fun `the offset includes daylight saving time`() {
        assertEquals("UTC+02:00", berlin.offsetName(Instant.parse("2026-07-01T00:00:00Z")))
        assertEquals("UTC+01:00", berlin.offsetName(Instant.parse("2026-01-01T00:00:00Z")))
        assertEquals("UTC", ZoneOffset.UTC.offsetName(Instant.EPOCH))
    }
}
