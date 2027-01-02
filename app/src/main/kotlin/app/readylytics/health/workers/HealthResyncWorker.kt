package app.readylytics.health.workers

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.readylytics.health.core.healthconnect.domain.sync.ForegroundSyncController
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeOrchestrator
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeOutcome
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeRequest
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.migration.DatabaseReadinessInspector
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionRevokedException
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation
import app.readylytics.health.core.model.domain.util.logE
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import java.time.LocalDate

/**
 * Durable foreground service around [HistoricalRecomputeOrchestrator], which holds the recompute
 * logic. This class parses the input, reports progress, and maps the outcome to a worker result.
 */
@HiltWorker
class HealthResyncWorker
    @AssistedInject
    constructor(
        @Assisted private val appContext: Context,
        @Assisted params: WorkerParameters,
        private val historicalRecomputeOrchestrator: Lazy<HistoricalRecomputeOrchestrator>,
        private val foregroundSyncController: Lazy<ForegroundSyncController>,
        private val databaseReadinessGate: DatabaseReadinessInspector,
    ) : CoroutineWorker(appContext, params) {
        private val progressThrottle = ProgressThrottle()

        override suspend fun doWork(): Result {
            if (databaseReadinessGate.inspect() != DatabaseReadiness.Ready) {
                return Result.retry()
            }
            val recomputeOrchestrator = historicalRecomputeOrchestrator.get()
            val syncController = foregroundSyncController.get()
            SyncNotifications.ensureChannel(appContext)
            runCatching { setForeground(buildForegroundInfo(appContext, null, 0, 0)) }

            syncController.onBackgroundRecalcStarted()
            var success = false
            return try {
                val outcome =
                    recomputeOrchestrator.run(inputData.toRecomputeRequest()) { phase, current, total ->
                        notifyProgress(syncController, phase, current, total)
                    }
                success = outcome == HistoricalRecomputeOutcome.COMPLETED
                if (success) Result.success() else Result.retry()
            } catch (e: TimeoutCancellationException) {
                Result.retry()
            } catch (e: CancellationException) {
                throw e
            } catch (e: HealthConnectPermissionRevokedException) {
                // Not Result.failure(): that also cancels every request queued behind this one, and
                // recompute-only requests do not need Health Connect. Retrying cannot help either;
                // the in-app permission flow asks the user, who can then start the resync again.
                logE(TAG, e) { "Resync worker stopped: Health Connect permission failure" }
                Result.success()
            } catch (e: Exception) {
                logE(TAG, e) { "Resync worker failed" }
                Result.retry()
            } finally {
                syncController.onBackgroundRecalcFinished(success)
                // WorkManager removes it only if the foreground service could be started.
                NotificationManagerCompat.from(appContext).cancel(SyncNotifications.NOTIFICATION_ID)
            }
        }

        private fun notifyProgress(
            syncController: ForegroundSyncController,
            phase: ResyncPhase,
            current: Int,
            total: Int,
        ) {
            syncController.onBackgroundRecalcProgress(phase, current, total)
            if (!progressThrottle.shouldPublish(phase, current, total)) return
            setProgressAsync(workDataOf(KEY_CURRENT to current, KEY_TOTAL to total))
            if (ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                try {
                    NotificationManagerCompat
                        .from(appContext)
                        .notify(
                            SyncNotifications.NOTIFICATION_ID,
                            SyncNotifications.buildProgressNotification(appContext, phase, current, total),
                        )
                } catch (_: SecurityException) {
                    // Ignore if notification permission revoked concurrently
                }
            }
        }

        override suspend fun getForegroundInfo(): ForegroundInfo {
            SyncNotifications.ensureChannel(appContext)
            return buildForegroundInfo(appContext, null, 0, 0)
        }

        companion object {
            private const val TAG = "HealthResyncWorker"
            const val KEY_CURRENT = "current"
            const val KEY_TOTAL = "total"
            const val KEY_RECOMPUTE_ONLY = "recompute_only"
            const val KEY_TRIGGER = "trigger"
            const val KEY_TRIGGER_DETAIL = "trigger_detail"
            const val KEY_RUN_ID = "run_id"
            const val KEY_PENDING_TICKETS_ONLY = "pending_tickets_only"
            const val KEY_RECOMPUTE_START_EPOCH_DAY = "recompute_start_epoch_day"
            const val KEY_RECOMPUTE_END_EPOCH_DAY = "recompute_end_epoch_day"
            const val KEY_RECOMPUTE_MODE = "recompute_mode"
            const val MODE_TRAINING_READINESS = "TRAINING_READINESS"
            const val MODE_SELECTED_WORKOUT_REPAIR = "SELECTED_WORKOUT_REPAIR"
            const val KEY_TRAINING_READINESS_SCALE = "training_readiness_scale"
            const val KEY_TRAINING_READINESS_WEIGHT = "training_readiness_weight"
        }
    }

private fun Data.toRecomputeRequest(): HistoricalRecomputeRequest =
    when (getString(HealthResyncWorker.KEY_RECOMPUTE_MODE)) {
        HealthResyncWorker.MODE_TRAINING_READINESS ->
            HistoricalRecomputeRequest.TrainingReadinessProjection(
                TrainingReadinessConfig.fromStored(
                    getFloat(
                        HealthResyncWorker.KEY_TRAINING_READINESS_SCALE,
                        SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE,
                    ),
                    getFloat(
                        HealthResyncWorker.KEY_TRAINING_READINESS_WEIGHT,
                        SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT,
                    ),
                ),
            )
        HealthResyncWorker.MODE_SELECTED_WORKOUT_REPAIR -> HistoricalRecomputeRequest.SelectedWorkoutRepair
        else ->
            HistoricalRecomputeRequest.Recompute(
                recomputeOnly = getBoolean(HealthResyncWorker.KEY_RECOMPUTE_ONLY, false),
                scope = recomputeScope(),
                runId = getString(HealthResyncWorker.KEY_RUN_ID),
                trigger = RecalcTrigger.fromName(getString(HealthResyncWorker.KEY_TRIGGER)),
                triggerDetail = getString(HealthResyncWorker.KEY_TRIGGER_DETAIL),
            )
    }

/** Work queued by a version that did not state a scope covers full history, the safe reading. */
private fun Data.recomputeScope(): RecomputeScope {
    val start = getLong(HealthResyncWorker.KEY_RECOMPUTE_START_EPOCH_DAY, -1L)
    return when {
        getBoolean(HealthResyncWorker.KEY_PENDING_TICKETS_ONLY, false) -> RecomputeScope.PendingTickets
        start < 0 -> RecomputeScope.FullHistory
        else -> {
            val end = getLong(HealthResyncWorker.KEY_RECOMPUTE_END_EPOCH_DAY, start)
            RecomputeScope.Range(
                ScoreInvalidation.AffectedRange(LocalDate.ofEpochDay(start), LocalDate.ofEpochDay(end)),
            )
        }
    }
}

private fun buildForegroundInfo(
    context: Context,
    phase: ResyncPhase?,
    current: Int,
    total: Int,
): ForegroundInfo =
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
        ForegroundInfo(
            SyncNotifications.NOTIFICATION_ID,
            SyncNotifications.buildProgressNotification(context, phase, current, total),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    } else {
        ForegroundInfo(
            SyncNotifications.NOTIFICATION_ID,
            SyncNotifications.buildProgressNotification(context, phase, current, total),
        )
    }
