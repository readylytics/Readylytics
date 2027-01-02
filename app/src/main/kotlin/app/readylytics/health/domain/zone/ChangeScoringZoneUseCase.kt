package app.readylytics.health.domain.zone

import app.readylytics.health.core.model.di.ApplicationScope
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.sync.DayKeyRekeyer
import app.readylytics.health.core.model.domain.sync.DirtyRangeStore
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.ScoringZoneChanger
import app.readylytics.health.core.model.domain.sync.ScoringZoneStore
import app.readylytics.health.core.model.domain.util.RetentionBounds
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.model.workers.WorkerScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

class ChangeScoringZoneUseCase
    @Inject
    constructor(
        private val preferences: UserPreferencesReader,
        private val zoneStore: ScoringZoneStore,
        private val mutationCoordinator: HealthMutationCoordinator,
        private val dayKeyRekeyer: DayKeyRekeyer,
        private val dirtyRangeStore: DirtyRangeStore,
        private val workerScheduler: WorkerScheduler,
        private val clock: Clock,
        @param:ApplicationScope private val appScope: CoroutineScope,
    ) : ScoringZoneChanger {
        override suspend fun change(zone: ZoneId) {
            appScope
                .async {
                    mutationCoordinator.withMutation {
                        // The days may already be in the zone of an unfinished change.
                        zoneStore.pendingZone()?.let { moveDaysTo(it) }
                        val previous = preferences.userPreferences.first().scoringZone()
                        try {
                            moveDaysTo(zone)
                        } catch (e: Throwable) {
                            undo(from = zone, to = previous)
                            throw e
                        }
                    }
                    resync()
                }.await()
        }

        override suspend fun finishInterruptedChange() {
            appScope
                .async {
                    val hasMoved =
                        mutationCoordinator.withMutation {
                            zoneStore.pendingZone()?.let { moveDaysTo(it) } != null
                        }
                    if (hasMoved) resync()
                }.await()
        }

        /**
         * Every sync holds the same lock from reading the zone to writing its last day, so none can
         * write a day of the old zone once the change is through.
         */
        private suspend fun moveDaysTo(zone: ZoneId) {
            val saved = preferences.userPreferences.first()
            zoneStore.beginChange(zone)
            // Without Health Connect access the resync does nothing. The ticket makes the next start
            // recompute what is stored. It comes before the move, so that only saving the zone can
            // still fail after it.
            val today = LocalDate.now(clock.withZone(zone))
            dirtyRangeStore.journalDirtyRange(
                start = RetentionBounds.resolveResyncStartDate(saved, today),
                endInclusive = today,
                reason = DIRTY_REASON,
                snapshotId = DIRTY_REASON,
            )
            dayKeyRekeyer.rekey(from = saved.scoringZone(), to = zone)
            zoneStore.completeChange(zone)
        }

        /**
         * The user is told that nothing changed, so it must not happen later either. If even this
         * fails, the change stays pending and the next start completes it, which keeps the days and
         * the saved zone consistent.
         */
        private suspend fun undo(
            from: ZoneId,
            to: ZoneId,
        ) = withContext(NonCancellable) {
            try {
                dayKeyRekeyer.rekey(from = from, to = to)
                zoneStore.cancelChange()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logE(TAG, e) { "Could not undo a failed time zone change" }
            }
        }

        /** The change is already saved here. If this fails, the journaled ticket still recomputes the days. */
        private suspend fun resync() {
            try {
                workerScheduler.scheduleResyncWorker(trigger = RecalcTrigger.SCORING_ZONE_CHANGE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logE(TAG, e) { "Could not queue the resync after a time zone change" }
            }
        }

        private companion object {
            const val DIRTY_REASON = "SCORING_ZONE_CHANGE"
            const val TAG = "ChangeScoringZone"
        }
    }
