package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.SyncResultCodes
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.sync.DirtyRangeStore
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation
import app.readylytics.health.core.model.domain.util.RetentionBounds
import java.time.LocalDate
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** The Health Connect changes already applied to Room, with the tokens that make them final. */
internal class DrainedChanges(
    val affectedDates: Set<LocalDate>,
    val nextTokens: Map<HealthDataType, String>,
    val nextIntervalTokens: Map<String, String>,
)

/** Applies the pending Health Connect changes to Room for [DailySyncUseCase]. */
internal class DailyChangeDrain(
    private val changeSynchronizer: HealthChangeSynchronizer,
    private val dirtyRangeStore: DirtyRangeStore,
) {
    suspend fun drain(
        prefs: UserPreferences,
        today: LocalDate,
    ): Result<DrainedChanges> {
        val affectedDates = mutableSetOf<LocalDate>()
        val nextIntervalTokens = mutableMapOf<String, String>()
        val nextTokens = mutableMapOf<HealthDataType, String>()
        var continuationRequired = true

        while (continuationRequired) {
            currentCoroutineContext().ensureActive()
            val outcome = changeSynchronizer.applyPendingChanges()
            affectedDates.addAll(outcome.affectedDates)

            // continuationRequired=true always pairs with requiresFullResync=true on
            // budget exhaustion (brief Step 3), so requiresFullResync alone must never
            // be latched into a persistent flag here -- only a genuine OTHER full-resync
            // reason (continuationRequired=false) is terminal. Returning immediately
            // inline (rather than setting a var read after the loop) means a later
            // iteration that successfully drains the backlog is never overridden by an
            // earlier budget-exhaustion iteration's transient requiresFullResync=true.
            if (outcome.requiresFullResync && !outcome.continuationRequired) {
                // No page of this call's token advanced far enough to be safely
                // tokenized, so nothing accumulated so far is committed. The caller
                // retries after a historical resync, which re-derives everything from
                // scratch.
                return Result.failure(
                    "Requires historical resync: ${outcome.fullResyncReason}",
                    SyncResultCodes.REQUIRES_HISTORICAL_RESYNC,
                )
            }

            nextTokens.putAll(outcome.nextTokens)
            nextIntervalTokens.putAll(outcome.nextIntervalTokens)
            continuationRequired = outcome.continuationRequired
            if (continuationRequired) {
                // Budget exhaustion: every page applied so far already committed its
                // own Room transaction, but NOT every write path also journals a
                // durable dirty-range ticket for its dates -- an EXERCISE upsert with
                // keep=true never runs deleteRecordsAndJournal
                // (HealthChangeSynchronizerImpl.persistPreparedWorkouts), and a
                // brand-new record of any type has no prior row for the delete-side
                // journal to resolve an affected date from (DeletionJournalContext
                // requires affected.isNotEmpty()). So this page's own affected dates
                // must be journaled here, before the candidate tokens below let the
                // next applyPendingChanges() call resume past this page -- otherwise a
                // crash before the walk-forward recompute further down runs leaves
                // nothing durable recording that this page's dates still need
                // recomputing, and a retry resumes from the committed token past them
                // forever (final-review Finding 1).
                journalContinuationTicket(
                    affectedDates = outcome.affectedDates,
                    retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today),
                    today = today,
                )
                // Persisting the candidate tokens now is what lets the next
                // applyPendingChanges() call resume past this point instead of
                // re-fetching -- and re-applying -- the same already-committed pages
                // forever.
                changeSynchronizer.commitTokens(outcome.nextTokens, outcome.nextIntervalTokens)
            }
        }
        return Result.success(DrainedChanges(affectedDates, nextTokens, nextIntervalTokens))
    }

    /**
     * Final-review fix (Finding 1): journals a durable dirty-range ticket covering
     * [affectedDates]' dependency closure, for [drain]'s mid-loop continuation commit. Budget
     * exhaustion there commits the change-synchronizer's candidate tokens past a page before
     * this run's own walk-forward recompute has reached that page's dates -- an EXERCISE
     * upsert with `keep=true` never runs `deleteRecordsAndJournal`
     * (`HealthChangeSynchronizerImpl.persistPreparedWorkouts`), and a brand-new record of any
     * type has no prior row for the delete-side journal to resolve an affected date from
     * (`DeletionJournalContext` requires `affected.isNotEmpty()`), so without this call nothing
     * durable records that those dates still need recompute if the process dies before the
     * walk-forward further down runs. Same increment-then-append pattern as
     * `SelectedSourcePrunerImpl.journalPrunedPage`, routed through [DirtyRangeStore.journalDirtyRange]
     * (rather than the Room DAOs that method injects directly) since this class lives across
     * the `core:healthconnect`/`core:database` module boundary and only holds this interface.
     * No-op when [affectedDates] is empty.
     */
    private suspend fun journalContinuationTicket(
        affectedDates: Set<LocalDate>,
        retentionStart: LocalDate,
        today: LocalDate,
    ) {
        if (affectedDates.isEmpty()) return
        val changed = ScoreInvalidation.AffectedRange(affectedDates.min(), affectedDates.max())
        ScoreInvalidation
            .dependencyClosure(changed, ScoreInvalidation.Reason.UNKNOWN, retentionStart, today)
            ?.let { closure ->
                dirtyRangeStore.journalDirtyRange(closure.start, closure.endInclusive, "UNKNOWN", "ACTIVE")
            }
    }
}
