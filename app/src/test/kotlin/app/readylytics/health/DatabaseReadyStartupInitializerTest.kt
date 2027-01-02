package app.readylytics.health

import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.repository.WorkoutTrimpBackfillStatus
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.workers.WorkerScheduler
import app.readylytics.health.core.scoring.domain.scoring.BackfillHistoricalBaselinesUseCase
import app.readylytics.health.data.preferences.PhysiologyPreferences
import app.readylytics.health.domain.migration.DatabaseMigrationUiState
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class DatabaseReadyStartupInitializerTest {
    private val mutationCoordinator = mockk<HealthMutationCoordinator>()
    private val backfill = mockk<BackfillHistoricalBaselinesUseCase>()
    private val mutationCoordinatorLazy = mockk<Lazy<HealthMutationCoordinator>>()
    private val backfillLazy = mockk<Lazy<BackfillHistoricalBaselinesUseCase>>()
    private val userPreferencesReader = mockk<UserPreferencesReader>()
    private val userPreferencesReaderLazy = mockk<Lazy<UserPreferencesReader>>()
    private val physiologyPreferences = mockk<PhysiologyPreferences>(relaxed = true)
    private val physiologyPreferencesLazy = mockk<Lazy<PhysiologyPreferences>>()
    private val workerScheduler = mockk<WorkerScheduler>(relaxed = true)

    @Test
    fun `migration-required startup does not resolve Room-backed lazies or schedule work`() =
        runTest {
            val initializer = createInitializer()

            initializer.initializeIfReady(DatabaseReadiness.MigrationRequired(fromVersion = 6))

            verify(exactly = 0) { mutationCoordinatorLazy.get() }
            verify(exactly = 0) { backfillLazy.get() }
            verify(exactly = 0) { userPreferencesReaderLazy.get() }
            verify(exactly = 0) { physiologyPreferencesLazy.get() }
            verify(exactly = 0) { workerScheduler.scheduleBirthdayWorker() }
            verify(exactly = 0) { workerScheduler.scheduleDataCleanupWorker() }
            verify(exactly = 0) { workerScheduler.schedulePeriodicSync(any()) }
        }

    @Test
    fun `ready startup resolves Room-backed lazies and initializes exactly once`() =
        runTest {
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 3
            val initializer = createInitializer(preferences = flowOf(startupPreferences(backgroundSyncEnabled = true)))

            initializer.initializeIfReady(DatabaseReadiness.Ready)
            initializer.initializeIfReady(DatabaseReadiness.Ready)

            verify(exactly = 1) { mutationCoordinatorLazy.get() }
            verify(exactly = 1) { backfillLazy.get() }
            verify(exactly = 1) { userPreferencesReaderLazy.get() }
            coVerify(exactly = 1) { backfill.execute() }
            verify(exactly = 1) { workerScheduler.scheduleBirthdayWorker() }
            verify(exactly = 1) { workerScheduler.scheduleDataCleanupWorker() }
            verify(exactly = 1) { workerScheduler.schedulePeriodicSync(30L) }
            verify(exactly = 0) { workerScheduler.cancelPeriodicSync() }
        }

    @Test
    fun `ready startup cancels periodic sync when background sync is disabled`() =
        runTest {
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            val initializer =
                createInitializer()

            initializer.initializeIfReady(DatabaseReadiness.Ready)

            verify(exactly = 1) { workerScheduler.scheduleBirthdayWorker() }
            verify(exactly = 1) { workerScheduler.scheduleDataCleanupWorker() }
            verify(exactly = 1) { workerScheduler.cancelPeriodicSync() }
            verify(exactly = 0) { workerScheduler.schedulePeriodicSync(any()) }
        }

    @Test
    fun `cancellation while reading settings resets guard so a later Ready retries`() =
        runTest {
            var preferenceReads = 0
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            val initializer =
                createInitializer(
                    preferences =
                        flow {
                            preferenceReads += 1
                            if (preferenceReads == WORKER_SCHEDULING_READ) {
                                throw CancellationException("settings read cancelled")
                            }
                            emit(startupPreferences(backgroundSyncEnabled = true))
                        },
                )

            var cancellationRethrown = false
            try {
                initializer.initializeIfReady(DatabaseReadiness.Ready)
            } catch (_: CancellationException) {
                cancellationRethrown = true
            }
            assertTrue(cancellationRethrown)
            initializer.initializeIfReady(DatabaseReadiness.Ready)

            verify(exactly = 2) { mutationCoordinatorLazy.get() }
            verify(exactly = 2) { backfillLazy.get() }
            coVerify(exactly = 2) { backfill.execute() }
            verify(exactly = 1) { workerScheduler.scheduleBirthdayWorker() }
            verify(exactly = 1) { workerScheduler.scheduleDataCleanupWorker() }
            verify(exactly = 1) { workerScheduler.schedulePeriodicSync(30L) }
        }

    @Test
    fun `cancellation during trimp migration resets guard and is rethrown`() =
        runTest {
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            var migrationCalls = 0
            coEvery { physiologyPreferences.migrateTrimpDefaultsIfNeeded() } coAnswers {
                migrationCalls++
                if (migrationCalls == 1) throw CancellationException("migration cancelled")
            }
            val initializer = createInitializer()

            var cancellationRethrown = false
            try {
                initializer.initializeIfReady(DatabaseReadiness.Ready)
            } catch (_: CancellationException) {
                cancellationRethrown = true
            }
            assertTrue(cancellationRethrown)
            assertEquals(StartupInitializationResult.COMPLETE, initializer.initializeIfReady(DatabaseReadiness.Ready))
            assertEquals(2, migrationCalls)
        }

    @Test
    fun `stable Ready state retries an ordinary settings failure and completes startup`() =
        runTest {
            var preferenceReads = 0
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            val preferences =
                flow {
                    preferenceReads += 1
                    if (preferenceReads == WORKER_SCHEDULING_READ) error("temporary settings failure")
                    emit(startupPreferences(backgroundSyncEnabled = true))
                }
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            val readiness = MutableStateFlow(DatabaseMigrationUiState(DatabaseReadiness.Ready))
            val coordinator =
                DatabaseReadyStartupCoordinator(
                    initializer = createInitializer(preferences = preferences),
                    retryDelaysMillis = listOf(1L),
                    waitBeforeRetry = {},
                )

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                coordinator.observe(readiness)
            }
            advanceUntilIdle()

            verify(exactly = 2) { mutationCoordinatorLazy.get() }
            verify(exactly = 1) { workerScheduler.scheduleBirthdayWorker() }
            verify(exactly = 1) { workerScheduler.scheduleDataCleanupWorker() }
            verify(exactly = 1) { workerScheduler.schedulePeriodicSync(30L) }
        }

    @Test
    fun `retry stops when readiness becomes non-Ready`() =
        runTest {
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            val readiness = MutableStateFlow(DatabaseMigrationUiState(DatabaseReadiness.Ready))
            val coordinator =
                DatabaseReadyStartupCoordinator(
                    initializer = createInitializer(preferences = flow { error("persistent settings failure") }),
                    retryDelaysMillis = listOf(1L, 2L),
                    waitBeforeRetry = {
                        readiness.value =
                            DatabaseMigrationUiState(
                                DatabaseReadiness.MigrationRequired(fromVersion = 6),
                            )
                    },
                )

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                coordinator.observe(readiness)
            }
            advanceUntilIdle()

            verify(exactly = 1) { mutationCoordinatorLazy.get() }
            verify(exactly = 0) { workerScheduler.schedulePeriodicSync(any()) }
        }

    @Test
    fun `cancelling readiness observation stops a pending retry`() =
        runTest {
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            val retryWaitStarted = CompletableDeferred<Unit>()
            val readiness = MutableStateFlow(DatabaseMigrationUiState(DatabaseReadiness.Ready))
            val coordinator =
                DatabaseReadyStartupCoordinator(
                    initializer = createInitializer(preferences = flow { error("persistent settings failure") }),
                    retryDelaysMillis = listOf(1L),
                    waitBeforeRetry = {
                        retryWaitStarted.complete(Unit)
                        awaitCancellation()
                    },
                )
            val observation =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    coordinator.observe(readiness)
                }

            retryWaitStarted.await()
            observation.cancelAndJoin()

            assertTrue(observation.isCancelled)
            verify(exactly = 1) { mutationCoordinatorLazy.get() }
            verify(exactly = 0) { workerScheduler.schedulePeriodicSync(any()) }
        }

    @Test
    fun `selected workout repair is enqueued once per cold start when the flag is unset`() =
        runTest {
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            val initializer = createInitializer()

            initializer.initializeIfReady(DatabaseReadiness.Ready)
            initializer.initializeIfReady(DatabaseReadiness.Ready)

            // Not a double-enqueue race: initializeDatabase() itself only ever runs once per
            // process (guarded by `initialized`), so the second initializeIfReady is a no-op.
            verify(exactly = 1) { workerScheduler.scheduleSelectedWorkoutRepair() }
        }

    @Test
    fun `selected workout repair is not re-enqueued once the flag is already set`() =
        runTest {
            every { mutationCoordinatorLazy.get() } returns mutationCoordinator
            every { backfillLazy.get() } returns backfill
            coEvery { mutationCoordinator.withMutation<Int>(any()) } coAnswers {
                firstArg<suspend () -> Int>().invoke()
            }
            coEvery { backfill.execute() } returns 0
            val initializer =
                createInitializer(
                    preferences = flowOf(startupPreferences().copy(selectedWorkoutRepairCompleted = true)),
                )

            initializer.initializeIfReady(DatabaseReadiness.Ready)

            verify(exactly = 0) { workerScheduler.scheduleSelectedWorkoutRepair() }
        }

    private fun startupPreferences(backgroundSyncEnabled: Boolean = false) =
        UserPreferences(
            scoringVersion = SettingsDefaults.CURRENT_SCORING_VERSION,
            backgroundSyncEnabled = backgroundSyncEnabled,
            backgroundSyncIntervalMinutes = 30,
        )

    private fun createInitializer(
        preferences: Flow<UserPreferences> = flowOf(startupPreferences()),
    ): DatabaseReadyStartupInitializer {
        every { userPreferencesReaderLazy.get() } returns userPreferencesReader
        every { physiologyPreferencesLazy.get() } returns physiologyPreferences
        every { userPreferencesReader.userPreferences } returns preferences
        return DatabaseReadyStartupInitializer(
            healthMutationCoordinator = mutationCoordinatorLazy,
            backfillHistoricalBaselines = backfillLazy,
            userPreferencesReader = userPreferencesReaderLazy,
            physiologyPreferences = physiologyPreferencesLazy,
            workerScheduler = workerScheduler,
            workoutTrimpBackfillStatus =
                Lazy {
                    object : WorkoutTrimpBackfillStatus {
                        override suspend fun hasUnbackfilledWorkouts(retentionStartMs: Long): Boolean = false
                    }
                },
            dirtyRangeStore = Lazy { mockk(relaxed = true) },
            clock = Clock.fixed(Instant.parse("2026-08-31T12:00:00Z"), ZoneOffset.UTC),
        )
    }

    private companion object {
        /** The recompute and repair checks read preferences first, and swallow ordinary failures. */
        const val WORKER_SCHEDULING_READ = 3
    }
}
