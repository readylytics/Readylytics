package app.readylytics.health.workers

import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.readylytics.health.core.model.data.preferences.BackupSchedule
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.sync.HistoricalRunIdentity
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.sync.ResyncCheckpoint
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation.AffectedRange
import app.readylytics.health.core.model.workers.WorkerScheduler
import dagger.Lazy
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class WorkerSchedulerTest {
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val workManagerLazy = mockk<Lazy<WorkManager>>()
    private val checkpointStore = mockk<ResyncCheckpointStore>()
    private val checkpointStoreLazy = mockk<Lazy<ResyncCheckpointStore>>()
    private lateinit var scheduler: WorkerScheduler

    @Before
    fun setUp() {
        every { workManagerLazy.get() } returns workManager
        every { checkpointStoreLazy.get() } returns checkpointStore
        every { checkpointStore.checkpoint } returns flowOf(null)
        every { workManager.getWorkInfosForUniqueWorkFlow(WorkerScheduler.RESYNC_WORK_NAME) } returns
            flowOf(emptyList())
        scheduler = WorkerSchedulerImpl(workManagerLazy, checkpointStoreLazy)
    }

    private fun savedRunIdentity(runId: String) =
        HistoricalRunIdentity.create(
            runId = runId,
            mode = HistoricalRunIdentity.MODE_FULL_INGEST,
            startDate = LocalDate.of(2026, 1, 1),
            endDate = LocalDate.of(2026, 1, 10),
            zoneId = ZoneId.of("Europe/Berlin"),
            prefs = UserPreferences(),
            startedAtEpochMs = 0L,
        )

    @Test
    fun `a full resync request is not marked recompute-only`() =
        runTest {
            val request = slot<OneTimeWorkRequest>()

            scheduler.scheduleResyncWorker(recomputeOnly = false)

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            assertFalse(
                request.captured.workSpec.input
                    .getBoolean(HealthResyncWorker.KEY_RECOMPUTE_ONLY, true),
            )
        }

    @Test
    fun `scheduleSelectedWorkoutRepair keeps existing unique work and sets the repair mode`() {
        val request = slot<OneTimeWorkRequest>()

        scheduler.scheduleSelectedWorkoutRepair()

        verify {
            workManager.enqueueUniqueWork(
                WorkerScheduler.RESYNC_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                capture(request),
            )
        }
        assertEquals(
            HealthResyncWorker.MODE_SELECTED_WORKOUT_REPAIR,
            request.captured.workSpec.input
                .getString(HealthResyncWorker.KEY_RECOMPUTE_MODE),
        )
    }

    @Test
    fun `scheduleResyncWorker threads the saved checkpoint's run id into the request`() =
        runTest {
            val runIdentity = savedRunIdentity("saved-run-123")
            every { checkpointStore.checkpoint } returns
                flowOf(
                    ResyncCheckpoint(
                        startDate = LocalDate.of(2026, 1, 1),
                        endDate = LocalDate.of(2026, 1, 10),
                        phase = ResyncPhase.INGEST,
                        nextDate = LocalDate.of(2026, 1, 3),
                        selectionHash = runIdentity.scoringSnapshotId,
                        runIdentity = runIdentity,
                    ),
                )
            val request = slot<OneTimeWorkRequest>()

            scheduler.scheduleResyncWorker(recomputeOnly = false)

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            assertEquals(
                "saved-run-123",
                request.captured.workSpec.input
                    .getString(HealthResyncWorker.KEY_RUN_ID),
            )
        }

    @Test
    fun `scheduleResyncWorker omits the run id when no checkpoint is saved`() =
        runTest {
            val request = slot<OneTimeWorkRequest>()

            scheduler.scheduleResyncWorker(recomputeOnly = false)

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            assertEquals(
                null,
                request.captured.workSpec.input
                    .getString(HealthResyncWorker.KEY_RUN_ID),
            )
        }

    @Test
    fun `database migration uses unique keep work with exponential backoff`() {
        val request = slot<OneTimeWorkRequest>()

        scheduler.scheduleDatabaseMigration()

        verify(exactly = 1) {
            workManager.enqueueUniqueWork(
                WorkerScheduler.DATABASE_MIGRATION_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                capture(request),
            )
        }
        assertEquals(DatabaseMigrationWorker::class.java.name, request.captured.workSpec.workerClassName)
        assertEquals(BackoffPolicy.EXPONENTIAL, request.captured.workSpec.backoffPolicy)
        assertEquals(30_000L, request.captured.workSpec.backoffDelayDuration)
        assertFalse(request.captured.workSpec.expedited)
    }

    @Test
    fun `recompute request appends behind active unique work`() =
        runTest {
            val request = slot<OneTimeWorkRequest>()

            scheduler.scheduleResyncWorker(recomputeOnly = true)

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            assertTrue(
                request.captured.workSpec.input
                    .getBoolean(HealthResyncWorker.KEY_RECOMPUTE_ONLY, false),
            )
        }

    @Test
    fun `recompute request with a date range carries both epoch-day bounds as input data`() =
        runTest {
            val request = slot<OneTimeWorkRequest>()
            val startDate = java.time.LocalDate.of(2026, 1, 1)
            val endDate = java.time.LocalDate.of(2026, 2, 1)

            scheduler.scheduleResyncWorker(
                recomputeOnly = true,
                scope = RecomputeScope.Range(AffectedRange(startDate, endDate)),
            )

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            val input = request.captured.workSpec.input
            assertEquals(startDate.toEpochDay(), input.getLong(HealthResyncWorker.KEY_RECOMPUTE_START_EPOCH_DAY, -1L))
            assertEquals(endDate.toEpochDay(), input.getLong(HealthResyncWorker.KEY_RECOMPUTE_END_EPOCH_DAY, -1L))
        }

    @Test
    fun `recompute request without a date range omits the epoch-day keys`() =
        runTest {
            val request = slot<OneTimeWorkRequest>()

            scheduler.scheduleResyncWorker(recomputeOnly = true)

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            val input = request.captured.workSpec.input
            assertEquals(-1L, input.getLong(HealthResyncWorker.KEY_RECOMPUTE_START_EPOCH_DAY, -1L))
            assertEquals(-1L, input.getLong(HealthResyncWorker.KEY_RECOMPUTE_END_EPOCH_DAY, -1L))
            assertFalse(input.getBoolean(HealthResyncWorker.KEY_PENDING_TICKETS_ONLY, false))
        }

    @Test
    fun `recompute request for pending tickets is marked as such`() =
        runTest {
            val request = slot<OneTimeWorkRequest>()

            scheduler.scheduleResyncWorker(recomputeOnly = true, scope = RecomputeScope.PendingTickets)

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            val input = request.captured.workSpec.input
            assertTrue(input.getBoolean(HealthResyncWorker.KEY_PENDING_TICKETS_ONLY, false))
            assertEquals(-1L, input.getLong(HealthResyncWorker.KEY_RECOMPUTE_START_EPOCH_DAY, -1L))
        }

    @Test
    fun `resync request carries its trigger and detail as input data`() =
        runTest {
            val request = slot<OneTimeWorkRequest>()

            scheduler.scheduleResyncWorker(
                trigger = RecalcTrigger.PERIODIC_SYNC_ESCALATION,
                triggerDetail = "Change token expired for HEART_RATE",
            )

            verify {
                workManager.enqueueUniqueWork(
                    WorkerScheduler.RESYNC_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    capture(request),
                )
            }
            val input = request.captured.workSpec.input
            assertEquals("PERIODIC_SYNC_ESCALATION", input.getString(HealthResyncWorker.KEY_TRIGGER))
            assertEquals("Change token expired for HEART_RATE", input.getString(HealthResyncWorker.KEY_TRIGGER_DETAIL))
        }

    @Test
    fun `first sync is never dropped in favour of a recompute-only request`() =
        runTest {
            assertEquals(ExistingWorkPolicy.APPEND_OR_REPLACE, firstSyncPolicyWith())
            assertEquals(
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                firstSyncPolicyWith(workInfo(WorkInfo.State.RUNNING, fullResync = false)),
            )
            assertEquals(
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                firstSyncPolicyWith(workInfo(WorkInfo.State.FAILED, fullResync = true)),
            )
        }

    @Test
    fun `first sync keeps a full resync that is running or queued`() =
        runTest {
            val running = workInfo(WorkInfo.State.RUNNING, fullResync = true, attempts = 1)
            assertEquals(ExistingWorkPolicy.KEEP, firstSyncPolicyWith(running))
            assertEquals(
                ExistingWorkPolicy.KEEP,
                firstSyncPolicyWith(
                    workInfo(WorkInfo.State.RUNNING, fullResync = false),
                    workInfo(WorkInfo.State.BLOCKED, fullResync = true),
                ),
            )
            assertEquals(
                ExistingWorkPolicy.KEEP,
                firstSyncPolicyWith(workInfo(WorkInfo.State.ENQUEUED, fullResync = true)),
            )
        }

    @Test
    fun `first sync restarts a full resync that waits out its retry delay`() =
        runTest {
            val waiting = workInfo(WorkInfo.State.ENQUEUED, fullResync = true, attempts = 1)
            assertEquals(ExistingWorkPolicy.REPLACE, firstSyncPolicyWith(waiting))
        }

    private fun workInfo(
        state: WorkInfo.State,
        fullResync: Boolean,
        attempts: Int = 0,
    ) = WorkInfo(
        id = UUID.randomUUID(),
        state = state,
        tags = if (fullResync) setOf(WorkerSchedulerImpl.FULL_RESYNC_TAG) else emptySet(),
        runAttemptCount = attempts,
    )

    @Test
    fun `no full resync is dropped in favour of a recompute-only request`() =
        runTest {
            val recompute = workInfo(WorkInfo.State.RUNNING, fullResync = false)
            fullResyncTriggers.forEach {
                assertEquals(it.name, ExistingWorkPolicy.APPEND_OR_REPLACE, policyWith(it, recompute))
            }
        }

    @Test
    fun `a full resync in progress makes another one redundant`() =
        runTest {
            val running = workInfo(WorkInfo.State.RUNNING, fullResync = true, attempts = 1)
            fullResyncTriggers.forEach { assertEquals(it.name, ExistingWorkPolicy.KEEP, policyWith(it, running)) }
        }

    @Test
    fun `only the user skips the retry delay of a waiting full resync`() =
        runTest {
            val waiting = workInfo(WorkInfo.State.ENQUEUED, fullResync = true, attempts = 1)

            assertEquals(ExistingWorkPolicy.REPLACE, policyWith(RecalcTrigger.USER_RESYNC, waiting))
            assertEquals(ExistingWorkPolicy.KEEP, policyWith(RecalcTrigger.PERIODIC_SYNC_ESCALATION, waiting))
        }

    private val fullResyncTriggers =
        listOf(
            RecalcTrigger.USER_RESYNC,
            RecalcTrigger.FIRST_SYNC,
            RecalcTrigger.CATCH_UP_CAP,
            RecalcTrigger.PERIODIC_SYNC_ESCALATION,
            RecalcTrigger.FOREGROUND_SYNC_ESCALATION,
        )

    private suspend fun firstSyncPolicyWith(vararg existing: WorkInfo): ExistingWorkPolicy =
        policyWith(RecalcTrigger.FIRST_SYNC, *existing)

    private suspend fun policyWith(
        trigger: RecalcTrigger,
        vararg existing: WorkInfo,
    ): ExistingWorkPolicy {
        val policy = slot<ExistingWorkPolicy>()
        val request = slot<OneTimeWorkRequest>()
        every { workManager.getWorkInfosForUniqueWorkFlow(WorkerScheduler.RESYNC_WORK_NAME) } returns
            flowOf(existing.toList())
        every {
            workManager.enqueueUniqueWork(WorkerScheduler.RESYNC_WORK_NAME, capture(policy), capture(request))
        } returns mockk(relaxed = true)

        scheduler.scheduleResyncWorker(trigger = trigger)

        assertTrue(WorkerSchedulerImpl.FULL_RESYNC_TAG in request.captured.tags)
        return policy.captured
    }

    @Test
    fun `cancelResyncWorker cancels unique work`() {
        scheduler.cancelResyncWorker()
        verify(exactly = 1) {
            workManager.cancelUniqueWork(WorkerScheduler.RESYNC_WORK_NAME)
        }
    }

    @Test
    fun `scheduleBackupWorker cancels work on MANUAL schedule`() {
        scheduler.scheduleBackupWorker(BackupSchedule.MANUAL)
        verify(exactly = 1) {
            workManager.cancelUniqueWork(WorkerScheduler.LOCAL_BACKUP_WORK_NAME)
        }
    }

    @Test
    fun `scheduleBackupWorker enqueues unique periodic work for DAILY`() {
        scheduler.scheduleBackupWorker(BackupSchedule.DAILY)
        verify(exactly = 1) {
            workManager.enqueueUniquePeriodicWork(
                WorkerScheduler.LOCAL_BACKUP_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                any<androidx.work.PeriodicWorkRequest>(),
            )
        }
    }

    @Test
    fun `scheduleBirthdayWorker enqueues unique periodic work`() {
        scheduler.scheduleBirthdayWorker()
        verify(exactly = 1) {
            workManager.enqueueUniquePeriodicWork(
                WorkerScheduler.BIRTHDAY_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                any<androidx.work.PeriodicWorkRequest>(),
            )
        }
    }

    @Test
    fun `schedulePeriodicSync enqueues unique periodic work`() {
        val request = slot<PeriodicWorkRequest>()

        scheduler.schedulePeriodicSync(15L)

        verify(exactly = 1) {
            workManager.enqueueUniquePeriodicWork(
                WorkerScheduler.PERIODIC_SYNC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                capture(request),
            )
        }

        val constraints = request.captured.workSpec.constraints
        assertTrue(constraints.requiresBatteryNotLow())
        assertFalse(constraints.requiresCharging())
        assertFalse(constraints.requiresDeviceIdle())
    }

    @Test
    fun `cancelPeriodicSync cancels unique work`() {
        scheduler.cancelPeriodicSync()
        verify(exactly = 1) {
            workManager.cancelUniqueWork(WorkerScheduler.PERIODIC_SYNC_WORK_NAME)
        }
    }

    @Test
    fun `scheduleDataCleanupWorker enqueues unique periodic work`() {
        scheduler.scheduleDataCleanupWorker()
        verify(exactly = 1) {
            workManager.enqueueUniquePeriodicWork(
                WorkerScheduler.DATA_CLEANUP_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                any<androidx.work.PeriodicWorkRequest>(),
            )
        }
    }
}
