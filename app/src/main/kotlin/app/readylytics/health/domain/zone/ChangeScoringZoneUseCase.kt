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
import app.readylytics.health.core.model.workers.WorkerScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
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
            appScope.async { moveDaysTo { zone } }.await()
        }

        override suspend fun finishInterruptedChange() {
            appScope.async { moveDaysTo { zoneStore.pendingZone() } }.await()
        }

        /**
         * Every sync holds the same lock from reading the zone to writing its last day, so none can
         * write a day of the old zone once the change is through.
         */
        private suspend fun moveDaysTo(target: suspend () -> ZoneId?) {
            val hasMoved =
                mutationCoordinator.withMutation {
                    val zone = target() ?: return@withMutation false
                    val saved = preferences.userPreferences.first()
                    zoneStore.beginChange(zone)
                    dayKeyRekeyer.rekey(from = saved.scoringZone(), to = zone)
                    // Without Health Connect access the resync below does nothing. The ticket makes
                    // the next start recompute what is stored.
                    val today = LocalDate.now(clock.withZone(zone))
                    dirtyRangeStore.journalDirtyRange(
                        start = RetentionBounds.resolveResyncStartDate(saved, today),
                        endInclusive = today,
                        reason = DIRTY_REASON,
                        snapshotId = DIRTY_REASON,
                    )
                    zoneStore.completeChange(zone)
                    true
                }
            if (hasMoved) workerScheduler.scheduleResyncWorker(trigger = RecalcTrigger.SCORING_ZONE_CHANGE)
        }

        private companion object {
            const val DIRTY_REASON = "SCORING_ZONE_CHANGE"
        }
    }
