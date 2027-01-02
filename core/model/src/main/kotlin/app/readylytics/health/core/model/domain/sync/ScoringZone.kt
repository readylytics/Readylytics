package app.readylytics.health.core.model.domain.sync

import java.time.ZoneId

/** Changes the zone that decides where one day ends and the next begins. */
interface ScoringZoneChanger {
    /**
     * Moves the stored days to [zone], saves it and queues a full resync. Waits for a running sync.
     * Continues when the caller is cancelled. When it throws, nothing has changed.
     */
    suspend fun change(zone: ZoneId)

    /** Completes a change the process did not survive. Does nothing when there is none. */
    suspend fun finishInterruptedChange()
}

/** Saves the zone in two steps, because preferences and database cannot be committed together. */
interface ScoringZoneStore {
    /** The zone of a change that was begun but not completed. */
    suspend fun pendingZone(): ZoneId?

    suspend fun beginChange(zone: ZoneId)

    suspend fun completeChange(zone: ZoneId)

    /** Forgets a begun change. The stored days must be in the saved zone. */
    suspend fun cancelChange()
}

/** Rewrites stored days, which are identified by their midnight, for another zone. */
interface DayKeyRekeyer {
    /** Keeps the calendar date of every row. Running it again with the same zones changes nothing. */
    suspend fun rekey(
        from: ZoneId,
        to: ZoneId,
    )
}
