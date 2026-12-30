package app.readylytics.health.core.model.domain.repository

import app.readylytics.health.core.model.domain.model.TimestampedTrimp
import java.time.LocalDate
import java.time.ZoneId

/** Multi-day series that scoring reads for load, RAS totals and the minimum-history guard. */
interface ScoringSeriesSource {
    suspend fun loadPreviousDaysRas(
        previousDaysMs: List<Long>,
        zoneId: ZoneId,
    ): List<DailyRasValues>

    suspend fun loadWorkoutTrimpPoints(
        fromMs: Long,
        toMs: Long,
    ): List<TimestampedTrimp>

    suspend fun loadEverydayTrimpPoints(
        fromMs: Long,
        toMs: Long,
    ): List<TimestampedTrimp>

    /**
     * True first-data day for the minimum-history guard: the earlier of the first ingested
     * daily summary and the first workout, unbounded by any lookback window. `null` means no
     * data exists yet.
     *
     * The workout lookup is skipped once the summary date alone already satisfies
     * [satisfiedBefore] (the guard cannot trigger for any earlier start), saving a query on
     * the common established-user path. Pass `null` to always resolve the exact earliest day.
     */
    suspend fun loadTrackingStartDate(
        zoneId: ZoneId,
        satisfiedBefore: LocalDate? = null,
    ): LocalDate?
}
