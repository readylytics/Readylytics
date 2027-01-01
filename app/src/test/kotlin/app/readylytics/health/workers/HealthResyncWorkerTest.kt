package app.readylytics.health.workers

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker.Result
import androidx.work.ProgressUpdater
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.readylytics.health.core.healthconnect.domain.sync.ForegroundSyncController
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeOrchestrator
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeOutcome
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeRequest
import app.readylytics.health.core.healthconnect.domain.sync.RecomputeProgress
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.migration.DatabaseReadinessInspector
import app.readylytics.health.core.model.domain.preferences.SettingsDefaults
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionRevokedException
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation.AffectedRange
import com.google.common.util.concurrent.Futures
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Input parsing, progress and result mapping. The recompute logic is tested in `core:healthconnect`. */
@RunWith(RobolectricTestRunner::class)
class HealthResyncWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val workerParams = mockk<WorkerParameters>(relaxed = true)
    private val orchestrator = mockk<HistoricalRecomputeOrchestrator>()
    private val orchestratorLazy = mockk<Lazy<HistoricalRecomputeOrchestrator>>()
    private val syncController = mockk<ForegroundSyncController>(relaxed = true)
    private val syncControllerLazy = mockk<Lazy<ForegroundSyncController>>()
    private val databaseReadinessGate = mockk<DatabaseReadinessInspector>()
    private val progressUpdater = mockk<ProgressUpdater>()

    @Before
    fun setUp() {
        val foregroundUpdater = mockk<ForegroundUpdater>()
        every { progressUpdater.updateProgress(any(), any(), any()) } returns Futures.immediateFuture(null)
        every { foregroundUpdater.setForegroundAsync(any(), any(), any()) } returns Futures.immediateFuture(null)
        every { workerParams.taskExecutor } returns mockk(relaxed = true)
        every { workerParams.inputData } returns Data.EMPTY
        every { workerParams.progressUpdater } returns progressUpdater
        every { workerParams.foregroundUpdater } returns foregroundUpdater
        every { orchestratorLazy.get() } returns orchestrator
        every { syncControllerLazy.get() } returns syncController
        every { databaseReadinessGate.inspect() } returns DatabaseReadiness.Ready
        coEvery { orchestrator.run(any(), any()) } returns HistoricalRecomputeOutcome.COMPLETED
    }

    @Test
    fun `getForegroundInfo uses resync notification id and data sync service type`() =
        runBlocking {
            val foregroundInfo = createWorker().getForegroundInfo()

            assertEquals(SyncNotifications.NOTIFICATION_ID, foregroundInfo.notificationId)
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, foregroundInfo.foregroundServiceType)
            assertEquals(SyncNotifications.CHANNEL_ID, foregroundInfo.notification.channelId)
        }

    @Test
    fun `worker progress keys stay stable`() {
        assertEquals("current", HealthResyncWorker.KEY_CURRENT)
        assertEquals("total", HealthResyncWorker.KEY_TOTAL)
    }

    @Test
    fun `progress reaches the shared banner and the WorkInfo`() =
        runBlocking {
            coEvery { orchestrator.run(any(), any()) } coAnswers {
                secondArg<RecomputeProgress>()(ResyncPhase.RECOMPUTE, 1, 10)
                HistoricalRecomputeOutcome.COMPLETED
            }

            assertEquals(Result.success(), createWorker().doWork())

            verifyOrder {
                syncController.onBackgroundRecalcStarted()
                syncController.onBackgroundRecalcProgress(ResyncPhase.RECOMPUTE, 1, 10)
                syncController.onBackgroundRecalcFinished(true)
            }
            val expected =
                workDataOf(HealthResyncWorker.KEY_CURRENT to 1, HealthResyncWorker.KEY_TOTAL to 10)
            verify(exactly = 1) { progressUpdater.updateProgress(any(), any(), expected) }
        }

    @Test
    fun `no notification stays behind when the foreground service could not start`() =
        runBlocking {
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            coEvery { orchestrator.run(any(), any()) } coAnswers {
                shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
                secondArg<RecomputeProgress>()(ResyncPhase.RECOMPUTE, 1, 10)
                assertEquals(1, shadowOf(manager).size())
                HistoricalRecomputeOutcome.COMPLETED
            }

            createWorker().doWork()

            assertEquals(0, shadowOf(manager).size())
        }

    @Test
    fun `an unfinished recompute is retried`() =
        runBlocking {
            coEvery { orchestrator.run(any(), any()) } returns HistoricalRecomputeOutcome.RETRY

            assertEquals(Result.retry(), createWorker().doWork())
            verify(exactly = 1) { syncController.onBackgroundRecalcFinished(false) }
        }

    @Test
    fun `an unexpected exception is retried`() =
        runBlocking {
            coEvery { orchestrator.run(any(), any()) } throws IllegalStateException("critical error")

            assertEquals(Result.retry(), createWorker().doWork())
            verify(exactly = 1) { syncController.onBackgroundRecalcFinished(false) }
        }

    @Test
    fun `a timeout is retried rather than treated as cancellation`() =
        runBlocking {
            coEvery { orchestrator.run(any(), any()) } coAnswers {
                withTimeout(1) { awaitCancellation() }
            }

            assertEquals(Result.retry(), createWorker().doWork())
        }

    @Test
    fun `a revoked Health Connect permission ends the run without cancelling queued requests`() =
        runBlocking {
            coEvery { orchestrator.run(any(), any()) } throws
                HealthConnectPermissionRevokedException(SecurityException("permission revoked"))

            // Result.failure() would cancel every recompute queued behind this one.
            assertEquals(Result.success(), createWorker().doWork())
            verify(exactly = 1) { syncController.onBackgroundRecalcFinished(false) }
        }

    @Test
    fun `cancellation propagates and clears the banner`() {
        coEvery { orchestrator.run(any(), any()) } throws CancellationException("stopped")

        assertFailsWith<CancellationException> { runBlocking { createWorker().doWork() } }
        verify(exactly = 1) { syncController.onBackgroundRecalcFinished(false) }
    }

    @Test
    fun `nothing backed by Room is created while the database is not ready`() =
        runBlocking {
            every { databaseReadinessGate.inspect() } returns DatabaseReadiness.MigrationRequired(6)

            assertEquals(Result.retry(), createWorker().doWork())
            verify(exactly = 0) { orchestratorLazy.get() }
            verify(exactly = 0) { syncControllerLazy.get() }
        }

    @Test
    fun `empty input requests a full resync`() {
        assertEquals(HistoricalRecomputeRequest.Recompute(), requestFor(Data.EMPTY))
    }

    @Test
    fun `recompute input carries range, run id and trigger`() {
        val start = LocalDate.of(2026, 1, 1)
        val end = LocalDate.of(2026, 1, 31)

        assertEquals(
            HistoricalRecomputeRequest.Recompute(
                recomputeOnly = true,
                scope = RecomputeScope.Range(AffectedRange(start, end)),
                runId = "run-123",
                trigger = RecalcTrigger.STARTUP_PENDING_DIRTY,
                triggerDetail = "detail",
            ),
            requestFor(
                workDataOf(
                    HealthResyncWorker.KEY_RECOMPUTE_ONLY to true,
                    HealthResyncWorker.KEY_RECOMPUTE_START_EPOCH_DAY to start.toEpochDay(),
                    HealthResyncWorker.KEY_RECOMPUTE_END_EPOCH_DAY to end.toEpochDay(),
                    HealthResyncWorker.KEY_RUN_ID to "run-123",
                    HealthResyncWorker.KEY_TRIGGER to RecalcTrigger.STARTUP_PENDING_DIRTY.name,
                    HealthResyncWorker.KEY_TRIGGER_DETAIL to "detail",
                ),
            ),
        )
    }

    @Test
    fun `pending-tickets input requests only the pending days`() {
        assertEquals(
            HistoricalRecomputeRequest.Recompute(recomputeOnly = true, scope = RecomputeScope.PendingTickets),
            requestFor(
                workDataOf(
                    HealthResyncWorker.KEY_RECOMPUTE_ONLY to true,
                    HealthResyncWorker.KEY_PENDING_TICKETS_ONLY to true,
                ),
            ),
        )
    }

    @Test
    fun `a range without an end covers its start day`() {
        val day = LocalDate.of(2026, 1, 1)

        assertEquals(
            HistoricalRecomputeRequest.Recompute(scope = RecomputeScope.Range(AffectedRange(day, day))),
            requestFor(workDataOf(HealthResyncWorker.KEY_RECOMPUTE_START_EPOCH_DAY to day.toEpochDay())),
        )
    }

    @Test
    fun `training readiness input carries the requested parameters`() {
        assertEquals(
            HistoricalRecomputeRequest.TrainingReadinessProjection(TrainingReadinessConfig.fromStored(100f, .9f)),
            requestFor(
                workDataOf(
                    HealthResyncWorker.KEY_RECOMPUTE_MODE to HealthResyncWorker.MODE_TRAINING_READINESS,
                    HealthResyncWorker.KEY_TRAINING_READINESS_SCALE to 100f,
                    HealthResyncWorker.KEY_TRAINING_READINESS_WEIGHT to .9f,
                ),
            ),
        )
    }

    @Test
    fun `training readiness input without parameters uses the defaults`() {
        assertEquals(
            HistoricalRecomputeRequest.TrainingReadinessProjection(
                TrainingReadinessConfig.fromStored(
                    SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE,
                    SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT,
                ),
            ),
            requestFor(workDataOf(HealthResyncWorker.KEY_RECOMPUTE_MODE to HealthResyncWorker.MODE_TRAINING_READINESS)),
        )
    }

    @Test
    fun `repair input requests the selected workout repair`() {
        assertEquals(
            HistoricalRecomputeRequest.SelectedWorkoutRepair,
            requestFor(
                workDataOf(HealthResyncWorker.KEY_RECOMPUTE_MODE to HealthResyncWorker.MODE_SELECTED_WORKOUT_REPAIR),
            ),
        )
    }

    @Test
    fun `an unknown mode falls back to a normal recompute`() {
        assertEquals(
            HistoricalRecomputeRequest.Recompute(recomputeOnly = true),
            requestFor(
                workDataOf(
                    HealthResyncWorker.KEY_RECOMPUTE_MODE to "not_a_real_mode",
                    HealthResyncWorker.KEY_RECOMPUTE_ONLY to true,
                ),
            ),
        )
    }

    private fun requestFor(input: Data): HistoricalRecomputeRequest =
        runBlocking {
            every { workerParams.inputData } returns input
            val request = slot<HistoricalRecomputeRequest>()
            coEvery { orchestrator.run(capture(request), any()) } returns HistoricalRecomputeOutcome.COMPLETED
            createWorker().doWork()
            request.captured
        }

    private fun createWorker() =
        HealthResyncWorker(
            appContext = context,
            params = workerParams,
            historicalRecomputeOrchestrator = orchestratorLazy,
            foregroundSyncController = syncControllerLazy,
            databaseReadinessGate = databaseReadinessGate,
        )
}
