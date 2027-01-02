package app.readylytics.health.workers

import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.core.model.workers.PeriodicWorkScheduler
import app.readylytics.health.core.model.workers.WorkerScheduler
import dagger.Lazy
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkerSchedulerImpl
    constructor(
        private val workManager: Lazy<WorkManager>,
        private val resyncCheckpointStore: Lazy<ResyncCheckpointStore>,
        periodic: PeriodicWorkScheduler,
    ) : WorkerScheduler,
        PeriodicWorkScheduler by periodic {
        // Dagger resolves this constructor: `periodic` (see the primary constructor above) has no
        // binding of its own -- it is always the real WorkManager-backed implementation, computed
        // here rather than left as an injectable parameter, purely so WorkerSchedulerImplTest's
        // existing 2-arg construction keeps working (WP-17/HC-102, boyscout TooManyFunctions split).
        @Inject
        constructor(
            workManager: Lazy<WorkManager>,
            resyncCheckpointStore: Lazy<ResyncCheckpointStore>,
        ) : this(workManager, resyncCheckpointStore, PeriodicWorkSchedulerImpl(workManager))

        companion object {
            const val RESYNC_WORK_NAME = WorkerScheduler.RESYNC_WORK_NAME
            const val DATABASE_MIGRATION_WORK_NAME = WorkerScheduler.DATABASE_MIGRATION_WORK_NAME

            /** Marks requests that read Health Connect, as opposed to recompute-only ones. */
            internal const val FULL_RESYNC_TAG = "full_resync"

            /** WorkManager input `Data` is capped at 10 KB; a diagnostic detail never needs more. */
            private const val MAX_DETAIL_CHARS = 1_000
        }

        override fun scheduleDatabaseMigration() {
            val request =
                OneTimeWorkRequestBuilder<DatabaseMigrationWorker>()
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()

            workManager.get().enqueueUniqueWork(
                DATABASE_MIGRATION_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /**
         * Enqueues the historical Health Connect resync (or, if [recomputeOnly], the SCORE-007
         * recompute-only pass) as a unique one-time foreground worker. Full resyncs pick their
         * policy in [fullResyncPolicy], while settings changes append a durable successor with
         * [ExistingWorkPolicy.APPEND_OR_REPLACE]. Rapid settings changes may queue redundant local
         * passes, but the final queued pass captures the newest preferences without silently losing
         * a request. Expedited so it starts promptly when explicitly requested.
         *
         * WP-10 review fix: also reads the currently saved [ResyncCheckpointStore] checkpoint (if
         * any) and, when it carries an immutable run identity, threads that same
         * [HealthResyncWorker.KEY_RUN_ID] into the enqueued input data so a resumed/re-enqueued
         * request references the existing saved run instead of `HistoricalRunResolver` always
         * minting a fresh one. Absent a saved checkpoint (first-ever run), the key is simply omitted
         * -- `HistoricalRunIdentity.create` falls back to a fresh UUID.
         */
        override suspend fun scheduleResyncWorker(
            recomputeOnly: Boolean,
            scope: RecomputeScope,
            trigger: RecalcTrigger,
            triggerDetail: String?,
        ) {
            val dataBuilder =
                Data
                    .Builder()
                    .putBoolean(HealthResyncWorker.KEY_RECOMPUTE_ONLY, recomputeOnly)
                    .putString(HealthResyncWorker.KEY_TRIGGER, trigger.name)
            triggerDetail?.let {
                dataBuilder.putString(HealthResyncWorker.KEY_TRIGGER_DETAIL, it.take(MAX_DETAIL_CHARS))
            }
            dataBuilder.putScope(scope)
            resyncCheckpointStore.get().checkpoint.first()?.runIdentity?.runId?.let {
                dataBuilder.putString(HealthResyncWorker.KEY_RUN_ID, it)
            }

            val request =
                OneTimeWorkRequestBuilder<HealthResyncWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setInputData(dataBuilder.build())
                    .apply { if (!recomputeOnly) addTag(FULL_RESYNC_TAG) }
                    .build()

            val existingWorkPolicy =
                if (recomputeOnly) ExistingWorkPolicy.APPEND_OR_REPLACE else fullResyncPolicy(trigger)

            workManager.get().enqueueUniqueWork(
                RESYNC_WORK_NAME,
                existingWorkPolicy,
                request,
            )
        }

        /**
         * KEEP alone would lose the request whenever a recompute occupies the chain, and a recompute
         * reads nothing from Health Connect. Only another full resync makes this one redundant. When
         * the user asked for it, one waiting out a retry delay is restarted right away; its
         * checkpoint makes the new request continue where the old one stopped.
         */
        private suspend fun fullResyncPolicy(trigger: RecalcTrigger): ExistingWorkPolicy {
            val unfinished =
                workManager
                    .get()
                    .getWorkInfosForUniqueWorkFlow(RESYNC_WORK_NAME)
                    .first()
                    .filterNot { it.state.isFinished }
            val only = unfinished.singleOrNull()
            return when {
                unfinished.none { FULL_RESYNC_TAG in it.tags } -> ExistingWorkPolicy.APPEND_OR_REPLACE
                trigger in USER_INITIATED_TRIGGERS && only?.isWaitingToRetry() == true -> ExistingWorkPolicy.REPLACE
                // One that is running may have read the days in the old zone.
                trigger == RecalcTrigger.SCORING_ZONE_CHANGE -> ExistingWorkPolicy.APPEND_OR_REPLACE
                else -> ExistingWorkPolicy.KEEP
            }
        }

        override fun cancelResyncWorker() {
            workManager.get().cancelUniqueWork(RESYNC_WORK_NAME)
        }

        override fun scheduleSelectedWorkoutRepair() {
            val data =
                Data
                    .Builder()
                    .putString(HealthResyncWorker.KEY_RECOMPUTE_MODE, HealthResyncWorker.MODE_SELECTED_WORKOUT_REPAIR)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<HealthResyncWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setInputData(data)
                    .build()

            workManager.get().enqueueUniqueWork(
                RESYNC_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /**
         * Task 4: enqueues the durable, parameter-only Training Readiness projection recompute
         * (settings explicit "Recalculate" action, task 5) into the same unique [RESYNC_WORK_NAME]
         * chain, always [ExistingWorkPolicy.APPEND_OR_REPLACE] -- a projection request never needs
         * [ExistingWorkPolicy.KEEP] since, unlike a full resync, it carries no Health Connect
         * ingestion to protect from being superseded.
         */
        override fun scheduleTrainingReadinessRecompute(config: TrainingReadinessConfig) {
            val data =
                Data
                    .Builder()
                    .putString(HealthResyncWorker.KEY_RECOMPUTE_MODE, HealthResyncWorker.MODE_TRAINING_READINESS)
                    .putFloat(HealthResyncWorker.KEY_TRAINING_READINESS_SCALE, config.residualFatigueScale)
                    .putFloat(HealthResyncWorker.KEY_TRAINING_READINESS_WEIGHT, config.loadBalanceWeight)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<HealthResyncWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setInputData(data)
                    .build()

            workManager.get().enqueueUniqueWork(
                RESYNC_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }
    }

private val USER_INITIATED_TRIGGERS =
    setOf(RecalcTrigger.FIRST_SYNC, RecalcTrigger.USER_RESYNC, RecalcTrigger.SCORING_ZONE_CHANGE)

private fun WorkInfo.isWaitingToRetry() = state == WorkInfo.State.ENQUEUED && runAttemptCount > 0

private fun Data.Builder.putScope(scope: RecomputeScope) {
    when (scope) {
        RecomputeScope.FullHistory -> Unit
        RecomputeScope.PendingTickets -> putBoolean(HealthResyncWorker.KEY_PENDING_TICKETS_ONLY, true)
        is RecomputeScope.Range -> {
            putLong(HealthResyncWorker.KEY_RECOMPUTE_START_EPOCH_DAY, scope.range.start.toEpochDay())
            putLong(HealthResyncWorker.KEY_RECOMPUTE_END_EPOCH_DAY, scope.range.endInclusive.toEpochDay())
        }
    }
}
