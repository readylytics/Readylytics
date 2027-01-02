package app.readylytics.health.workers

import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.model.domain.sync.HistoricalResyncState
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.workers.WorkerScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HistoricalResyncControllerImpl
    @Inject
    constructor(
        private val workerScheduler: WorkerScheduler,
        workManager: WorkManager,
    ) : HistoricalResyncController {
        override val state: Flow<HistoricalResyncState> =
            workManager
                .getWorkInfosForUniqueWorkFlow(WorkerScheduler.RESYNC_WORK_NAME)
                .map { workInfos ->
                    // Requests queue up behind each other, and finished ones stay in the list.
                    val progress = workInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }?.progress
                    HistoricalResyncState(
                        running = workInfos.any { !it.state.isFinished },
                        current = progress?.getInt(HealthResyncWorker.KEY_CURRENT, 0) ?: 0,
                        total = progress?.getInt(HealthResyncWorker.KEY_TOTAL, 0) ?: 0,
                    )
                }

        override suspend fun requestHistoricalResync() {
            workerScheduler.scheduleResyncWorker(trigger = RecalcTrigger.USER_RESYNC)
        }

        override suspend fun requestScoreRecompute() {
            workerScheduler.scheduleResyncWorker(recomputeOnly = true)
        }

        override fun schedulePeriodicSync(intervalMinutes: Long) {
            workerScheduler.schedulePeriodicSync(intervalMinutes)
        }

        override fun cancelPeriodicSync() {
            workerScheduler.cancelPeriodicSync()
        }
    }
