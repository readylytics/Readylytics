package app.readylytics.health.feature.settings.zone

import java.time.Instant
import java.time.ZoneId

/** `Europe/Berlin` and the like; aliases such as `EST` and fixed `Etc/GMT+5` offsets only confuse. */
private val HIDDEN_PREFIXES = listOf("Etc/", "SystemV/", "US/", "Brazil/", "Canada/", "Chile/", "Mexico/")

/** All selectable zones in alphabetical order, with [pinned] ones first. */
internal fun selectableZones(pinned: List<ZoneId>): List<ZoneId> {
    val regions =
        ZoneId
            .getAvailableZoneIds()
            .filter { id -> '/' in id && HIDDEN_PREFIXES.none(id::startsWith) }
            .sorted()
            .map(ZoneId::of)
    return (pinned + regions).distinct()
}

/** Matches every word of [query] anywhere in the name, so "new york" finds `America/New_York`. */
internal fun List<ZoneId>.matching(query: String): List<ZoneId> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return filter { zone -> words.all { zone.displayName().contains(it, ignoreCase = true) } }
}

internal fun ZoneId.displayName(): String = id.replace('_', ' ')

/** The offset from UTC at [at], for example `UTC+02:00`. */
internal fun ZoneId.offsetName(at: Instant): String =
    when (val offset = rules.getOffset(at).id) {
        "Z" -> "UTC"
        else -> "UTC$offset"
    }
