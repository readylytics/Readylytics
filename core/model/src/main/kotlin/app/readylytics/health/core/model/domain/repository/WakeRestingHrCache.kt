package app.readylytics.health.core.model.domain.repository

/**
 * Remembers the wake-up resting HR per measurement window, so a multi-day pass reads each night's
 * window once instead of once per day whose 30-day baseline includes it.
 *
 * Only valid while the heart-rate samples cannot change, i.e. for a single recompute or backfill.
 * "Too little data" (null) is a result and is remembered too.
 */
class WakeRestingHrCache {
    private val values = mutableMapOf<Pair<Long, Long>, Int?>()

    suspend fun getOrLoad(
        startMs: Long,
        endMs: Long,
        load: suspend () -> Int?,
    ): Int? {
        val key = startMs to endMs
        if (key !in values) values[key] = load()
        return values[key]
    }
}
