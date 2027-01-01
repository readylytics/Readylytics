package app.readylytics.health.core.model.domain.date

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The app's clock. Its zone is the saved scoring zone rather than the device's, so that
 * `LocalDate.now(clock)` is the day the scores belong to, also while travelling.
 *
 * Reading the preferences sets the zone; until the first read it is the zone of [source].
 */
class ScoringZoneClock(
    private val source: Clock,
) : Clock() {
    private val currentZone = MutableStateFlow(source.zone)
    val scoringZone: StateFlow<ZoneId> = currentZone.asStateFlow()

    fun useZone(zone: ZoneId) {
        currentZone.value = zone
    }

    override fun getZone(): ZoneId = currentZone.value

    override fun withZone(zone: ZoneId): Clock = source.withZone(zone)

    override fun instant(): Instant = source.instant()

    override fun millis(): Long = source.millis()
}
