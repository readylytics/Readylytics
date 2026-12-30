package app.readylytics.health.workers

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.readylytics.health.core.healthconnect.domain.sync.ForegroundSyncController
import app.readylytics.health.core.healthconnect.domain.sync.HealthSyncUseCase
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.migration.DatabaseReadinessInspector
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionRevokedException
import app.readylytics.health.core.model.domain.repository.HealthConnectReadBlockedException
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.model.workers.WorkerScheduler
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import app.readylytics.health.core.model.domain.model.Result as DomainResult

/**
 * Short-lived periodic worker for "Background Sync": pulls the last 2 days of Health Connect
 * data via [HealthSyncUseCase.sync], sharing [HealthSyncUseCase]'s mutex with the foreground and
 * resync flows so they never run concurrently. Runs as a standard (non-foreground) worker — the
 * app holds READ_HEALTH_DATA_IN_BACKGROUND, so no foreground service is needed, and starting one
 * from a periodic background worker risks ForegroundServiceStartNotAllowedException on API 34+.
 * Shows a transient silent notification while running and dismisses it when done. If bounded sync
 * detects older changes, this worker enqueues the durable full historical resync worker instead
 * of retrying periodic work.
 */
@HiltWorker
class PeriodicHealthSyncWorker
    @AssistedInject
    constructor(
        @Assisted private val appContext: Context,
        @Assisted params: WorkerParameters,
        private val healthSyncUseCase: Lazy<HealthSyncUseCase>,
        private val foregroundSyncController: Lazy<ForegroundSyncController>,
        private val workerScheduler: WorkerScheduler,
        private val databaseReadinessGate: DatabaseReadinessInspector,
    ) : CoroutineWorker(appContext, params) {
        @SuppressLint("MissingPermission")
        override suspend fun doWork(): Result {
            if (databaseReadinessGate.inspect() != DatabaseReadiness.Ready) {
                return Result.retry()
            }
            val syncUseCase = healthSyncUseCase.get()
            val syncController = foregroundSyncController.get()
            SyncNotifications.ensureBackgroundSyncChannel(appContext)
            val notificationManager = NotificationManagerCompat.from(appContext)
            runCatching {
                notificationManager.notify(
                    SyncNotifications.BACKGROUND_SYNC_NOTIFICATION_ID,
                    SyncNotifications.buildBackgroundSyncNotification(appContext),
                )
            }

            syncController.onBackgroundRecalcStarted()
            var success = false
            return try {
                val result = syncUseCase.sync(windowDays = WINDOW_DAYS)
                when {
                    result.isSuccess -> {
                        success = true
                        Result.success()
                    }
                    result is DomainResult.Failure &&
                        result.code == REQUIRES_HISTORICAL_RESYNC -> {
                        workerScheduler.scheduleResyncWorker(
                            trigger = RecalcTrigger.PERIODIC_SYNC_ESCALATION,
                            triggerDetail = result.reason,
                        )
                        Result.success()
                    }
                    // Background access is off, so an early retry would be refused as well; the
                    // next period tries again.
                    result is DomainResult.Failure &&
                        result.code == HealthConnectReadBlockedException.RESULT_CODE -> Result.failure()
                    else -> Result.retry()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                logE(TAG, e) { "Periodic sync worker failed" }
                Result.failure()
            } catch (e: HealthConnectPermissionRevokedException) {
                logE(TAG, e) { "Periodic sync worker failed" }
                Result.failure()
            } catch (e: Exception) {
                logE(TAG, e) { "Periodic sync worker failed" }
                Result.retry()
            } finally {
                syncController.onBackgroundRecalcFinished(success)
                runCatching {
                    notificationManager.cancel(SyncNotifications.BACKGROUND_SYNC_NOTIFICATION_ID)
                }
            }
        }

        companion object {
            private const val TAG = "PeriodicHealthSyncWorker"
            private const val WINDOW_DAYS = 2
            private const val REQUIRES_HISTORICAL_RESYNC = "REQUIRES_HISTORICAL_RESYNC"
        }
    }
