package app.readylytics.health.core.model.domain.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

fun LocalDate.toMidnightEpochMilli(zoneId: ZoneId): Long =
    this.atStartOfDay(zoneId).toInstant().toEpochMilli()

/** Calendar day containing this epoch-ms instant in [zoneId] (inverse of [toMidnightEpochMilli]). */
fun Long.toLocalDateIn(zoneId: ZoneId): LocalDate = Instant.ofEpochMilli(this).atZone(zoneId).toLocalDate()
