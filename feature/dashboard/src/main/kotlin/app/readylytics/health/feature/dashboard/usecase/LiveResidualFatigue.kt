package app.readylytics.health.feature.dashboard.usecase

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailySeries

/**
 * Outcome of the dashboard's live residual-fatigue lookup.
 *
 * A plain `Float?` cannot express this: "no live value" means two different things with two
 * different fallbacks. For a finished day the persisted end-of-day snapshot is the correct final
 * answer; for the current day a missing live value means the metric is genuinely *unknown*, and
 * substituting the snapshot would silently understate fatigue (the snapshot's never-backfilled gate
 * only looks at workouts starting before today, so a workout logged today whose TRIMP was never
 * backfilled contributes zero to it instead of blocking it). Modelling the two cases separately
 * makes that conflation unrepresentable.
 */
sealed interface LiveResidualFatigue {
    /** Selected day already ended — use the persisted `DailySummary.residualFatigue` snapshot. */
    data object NotApplicable : LiveResidualFatigue

    /**
     * Current day, but no live value could be produced: the metric is disabled, a retained workout
     * was never backfilled (unknown, not low — HIGH-2), or the lookup itself failed. Renders
     * NO_DATA; must never fall through to the persisted snapshot.
     */
    data object Unavailable : LiveResidualFatigue

    /** Current day, fatigue decayed through the present moment. */
    data class Value(
        val fatigue: Float,
    ) : LiveResidualFatigue
}

/** The card shows the fatigue decayed to now, so its series has to end on the same number. */
internal fun Map<CardId, DailySeries>.endingOnLiveResidualFatigue(
    live: LiveResidualFatigue,
): Map<CardId, DailySeries> {
    val series = get(CardId.RESIDUAL_FATIGUE) ?: return this
    return when (live) {
        is LiveResidualFatigue.Value -> this + (CardId.RESIDUAL_FATIGUE to series.withLastValue(live.fatigue))
        LiveResidualFatigue.Unavailable -> this + (CardId.RESIDUAL_FATIGUE to series.withLastValue(null))
        LiveResidualFatigue.NotApplicable -> this
    }
}
