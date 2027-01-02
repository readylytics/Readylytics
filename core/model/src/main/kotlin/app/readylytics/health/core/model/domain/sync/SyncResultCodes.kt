package app.readylytics.health.core.model.domain.sync

/** `Result.Failure.code` values of a daily sync that callers act on. */
object SyncResultCodes {
    /** The change tokens no longer cover the gap, so only a full historical resync can close it. */
    const val REQUIRES_HISTORICAL_RESYNC = "REQUIRES_HISTORICAL_RESYNC"

    /** The day holds too much data to read in the foreground; the background sync reads it later. */
    const val DEFERRED_DAILY_SYNC = "DEFERRED_DAILY_SYNC"
}
