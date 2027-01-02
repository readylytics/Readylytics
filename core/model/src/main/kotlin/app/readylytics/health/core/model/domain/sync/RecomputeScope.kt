package app.readylytics.health.core.model.domain.sync

/**
 * The days a recompute-only run covers. Always stated by the caller: "no range given" used to mean
 * both "everything" and "whatever is pending", so a full re-score could silently cover only the
 * pending days, and a drain that found nothing pending could re-score years of history.
 */
sealed interface RecomputeScope {
    /** Every retained day, whether or not anything is pending. */
    data object FullHistory : RecomputeScope

    /** Only the days of pending dirty tickets. Does nothing when none are pending. */
    data object PendingTickets : RecomputeScope

    data class Range(
        val range: ScoreInvalidation.AffectedRange,
    ) : RecomputeScope
}
