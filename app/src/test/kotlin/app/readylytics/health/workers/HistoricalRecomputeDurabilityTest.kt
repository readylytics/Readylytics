package app.readylytics.health.workers

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.local.HealthMutationCoordinatorImpl
import app.readylytics.health.core.database.data.local.HealthRecordDaos
import app.readylytics.health.core.database.data.local.RoomDirtyRangeStore
import app.readylytics.health.core.database.data.local.RoomTransactionRunner
import app.readylytics.health.core.database.data.local.SelectedSourcePrunerImpl
import app.readylytics.health.core.databaseschema.data.local.entity.HealthMutationStateEntity
import app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity
import app.readylytics.health.core.healthconnect.domain.sync.FullHistoricalResyncUseCase
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeOrchestrator
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeOutcome
import app.readylytics.health.core.healthconnect.domain.sync.HistoricalRecomputeRequest
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.sync.RecomputeScope
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation.AffectedRange
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals

/**
 * Runs [HistoricalRecomputeOrchestrator] against a real Room database, so the tickets and deletes a
 * retry relies on are genuinely durable. Only the recompute itself is mocked.
 */
@RunWith(RobolectricTestRunner::class)
class HistoricalRecomputeDurabilityTest {
    private val clock = Clock.fixed(Instant.parse("2026-05-01T12:00:00Z"), ZoneOffset.UTC)
    private val today = LocalDate.of(2026, 5, 1)
    private val resync = mockk<FullHistoricalResyncUseCase>()
    private val settings = mockk<SettingsRepository>(relaxed = true)
    private val database = buildInMemoryDatabase()
    private val store = RoomDirtyRangeStore(database.dirtyRangeDao(), database.healthMutationStateDao())

    @After
    fun closeDatabase() = database.close()

    @Test
    fun `expired dirty work is trimmed before the pending range is chosen`() =
        runBlocking {
            val cutoff = today.minusDays(30)
            repeat(105) { store.append(cutoff.minusDays(10), cutoff.minusDays(1), "EXPIRED", "snapshot") }
            val retainedId = store.append(cutoff.minusDays(4), cutoff.plusDays(2), "OVERLAP", "snapshot")
            givenPreferences(UserPreferences(retentionDaysEnabled = true, retentionDays = 30, scoringZoneId = "UTC"))
            coEvery { resync.execute(any(), any(), any(), any()) } returns Result.Success(Unit)

            val outcome =
                run(
                    HistoricalRecomputeRequest.Recompute(
                        recomputeOnly = true,
                        scope = RecomputeScope.PendingTickets,
                    ),
                )

            assertEquals(HistoricalRecomputeOutcome.COMPLETED, outcome)
            coVerify(exactly = 1) { resync.execute(true, AffectedRange(cutoff, cutoff.plusDays(2)), any(), any()) }
            assertEquals(listOf(retainedId to cutoff), store.pending(100).map { it.id to it.nextDay })
        }

    /**
     * The first attempt deletes the excluded workout, then its recompute fails, as if the worker had
     * been killed in between. The second attempt finds nothing left to delete, but the ticket from
     * the first still makes it recompute the affected date before the repair is marked done.
     */
    @Test
    fun `a repair whose recompute failed recovers from the surviving ticket`() =
        runBlocking {
            givenPreferences(
                UserPreferences(
                    deviceByDataType = mapOf(HealthDataType.EXERCISE.name to "Watch"),
                    retentionDaysEnabled = false,
                    scoringZoneId = "UTC",
                ),
            )
            val timestamp = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            database.workoutDao().upsertAll(
                listOf(
                    repairWorkoutRecord("kept", timestamp, "Watch"),
                    repairWorkoutRecord("excluded", timestamp, "Phone"),
                ),
            )

            coEvery { resync.execute(true, any(), any(), any()) } returns Result.Failure("boom", "ERR")
            assertEquals(HistoricalRecomputeOutcome.RETRY, run(HistoricalRecomputeRequest.SelectedWorkoutRepair))
            coVerify(exactly = 0) { settings.updateSelectedWorkoutRepairCompleted(any()) }
            assertEquals(listOf("kept"), database.workoutDao().getSince(0).map { it.id })
            assertEquals(today, store.pending(10).single().nextDay)

            val recomputed = mutableListOf<AffectedRange?>()
            coEvery { resync.execute(true, any(), any(), any()) } coAnswers {
                recomputed += secondArg<AffectedRange?>()
                Result.Success(Unit)
            }
            assertEquals(HistoricalRecomputeOutcome.COMPLETED, run(HistoricalRecomputeRequest.SelectedWorkoutRepair))
            assertEquals(today, recomputed.single()?.start)
            coVerify(exactly = 1) { settings.updateSelectedWorkoutRepairCompleted(true) }
            assertEquals(listOf("kept"), database.workoutDao().getSince(0).map { it.id })
        }

    private fun givenPreferences(prefs: UserPreferences) {
        every { settings.userPreferences } returns MutableStateFlow(prefs)
    }

    private suspend fun run(request: HistoricalRecomputeRequest) =
        HistoricalRecomputeOrchestrator(
            fullHistoricalResyncUseCase = resync,
            settingsRepository = settings,
            dirtyRangeStore = store,
            selectedSourcePruner = buildRealPruner(database, store),
            healthMutationCoordinator = HealthMutationCoordinatorImpl(database.healthMutationStateDao()),
            diagnosticRecorder = mockk(relaxed = true),
            clock = clock,
        ).run(request) { _, _, _ -> }

    private fun buildInMemoryDatabase(): HealthDatabase {
        val database =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HealthDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        runBlocking {
            database.healthMutationStateDao().upsert(HealthMutationStateEntity(id = 1, sourceGeneration = 1))
        }
        return database
    }

    private fun buildRealPruner(
        database: HealthDatabase,
        store: RoomDirtyRangeStore,
    ) = SelectedSourcePrunerImpl(
        transactionRunner = RoomTransactionRunner(database),
        daos =
            HealthRecordDaos(
                sleepSessionDao = database.sleepSessionDao(),
                sleepStageDao = database.sleepStageDao(),
                heartRateDao = database.heartRateDao(),
                hrvDao = database.hrvDao(),
                workoutDao = database.workoutDao(),
                workoutRoutePointDao = database.workoutRoutePointDao(),
                weightRecordDao = database.weightRecordDao(),
                bodyFatRecordDao = database.bodyFatRecordDao(),
                bloodPressureRecordDao = database.bloodPressureRecordDao(),
                oxygenSaturationRecordDao = database.oxygenSaturationRecordDao(),
                bodyTemperatureRecordDao = database.bodyTemperatureRecordDao(),
                stepRecordDao = database.stepRecordDao(),
                sourceRecordDao = database.sourceRecordDao(),
                minuteBucketMaintenanceDao = database.minuteBucketMaintenanceDao(),
            ),
        dirtyRangeStore = store,
        healthMutationStateDao = database.healthMutationStateDao(),
    )

    /** Minimal real [WorkoutRecordEntity] for the repair test. */
    private fun repairWorkoutRecord(
        id: String,
        startTime: Long,
        deviceName: String?,
    ) = WorkoutRecordEntity(
        id = id,
        startTime = startTime,
        endTime = startTime + 3_600_000L,
        exerciseType = "RUNNING",
        durationMinutes = 60,
        zone1Minutes = 0f,
        zone2Minutes = 0f,
        zone3Minutes = 0f,
        zone4Minutes = 0f,
        zone5Minutes = 0f,
        trimp = 10f,
        avgHr = 120f,
        deviceName = deviceName,
    )
}
