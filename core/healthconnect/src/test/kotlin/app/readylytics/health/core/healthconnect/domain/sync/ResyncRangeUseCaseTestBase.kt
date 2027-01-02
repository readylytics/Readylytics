package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.*
import app.readylytics.health.core.model.domain.sync.DirtyRangeStore
import app.readylytics.health.core.healthconnect.testutil.FIXED_TEST_CLOCK
import app.readylytics.health.core.scoring.domain.recompute.DailyRecomputeSupport
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.HealthConnectRepository
import app.readylytics.health.core.model.domain.repository.ReadOutcome
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import app.readylytics.health.core.model.domain.repository.WalkForwardFatigueContext
import app.readylytics.health.core.model.domain.repository.WalkForwardTrimpContext
import app.readylytics.health.core.model.domain.sync.link.SessionLinkReconciler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.TreeMap

/** A [ResyncRangeUseCase] over mocked Health Connect and scoring, for its test classes. */
abstract class ResyncRangeUseCaseTestBase {
    protected val hcRepo = mockk<HealthConnectRepository>(relaxed = true)
    protected val healthIngestionStore = mockk<HealthIngestionStore>(relaxed = true)
    protected val settingsRepo = mockk<SettingsRepository>(relaxed = true)
    protected val scoringRepository = mockk<ScoringRepository>(relaxed = true)
    protected val sessionLinkReconciler = mockk<SessionLinkReconciler>(relaxed = true)
    protected val changeSynchronizer = mockk<HealthChangeSynchronizer>(relaxed = true)
    protected val selectedSourcePruner = mockk<SelectedSourcePruner>(relaxed = true)
    protected val checkpointStore = InMemoryResyncCheckpointStore()
    protected val transactionRunner = RecordingTransactionRunner()
    protected val dirtyRangeStore =
        mockk<DirtyRangeStore>(relaxed = true) { coEvery { pending(any()) } returns emptyList() }

    // Required (no default) since the final-review fix: production binds RoomScanStagingStore via
    // Hilt, so tests must name their store explicitly rather than inherit a heap-backed default.
    protected val staging = FakeScanStagingStore()

    protected lateinit var useCase: ResyncRangeUseCase

    @Before
    fun setUpUseCase() {
        coEvery { changeSynchronizer.applyPendingChanges() } returns HealthChangeSyncOutcome(emptySet(), false)
        every { settingsRepo.userPreferences } returns flowOf(UserPreferences())
        // PERF-002/WP-20/WP-22: every non-empty RECOMPUTE range now fetches batched TRIMP-series and
        // baseline contexts once up front via these methods before calling the 6-arg
        // computeAndPersistDailySummary overload.
        coEvery { scoringRepository.fetchWalkForwardTrimpContext(any(), any(), any()) } returns
            WalkForwardTrimpContext(TreeMap(), TreeMap())
        coEvery { scoringRepository.fetchWalkForwardBaselineContext(any(), any(), any()) } returns
            WalkForwardBaselineContext(emptyList())
        // WP-27: the walk-forward also prefetches one mutable residual-fatigue accumulator per run.
        // A relaxed mock would return null here, and the recompute loop's non-null-context guard
        // would then silently fall back to the 3-arg recomputeDay (no fatigue computed) -- stub it
        // so the walk-forward actually exercises the 6-arg path.
        coEvery { scoringRepository.fetchWalkForwardFatigueContext(any(), any(), any(), any()) } returns
            WalkForwardFatigueContext(emptyList())
        coEvery { hcRepo.readSleepSessions(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readExerciseSessionsWithCompletion(any(), any(), any()) } coAnswers {
            app.readylytics.health.core.model.domain.repository.ExerciseSessionRead(
                hcRepo.readExerciseSessions(firstArg(), secondArg(), true, thirdArg()),
            )
        }

        coEvery { hcRepo.readExerciseSessions(any(), any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readHeartRateSamplesPaged(any(), any(), any(), any(), any()) } returns
            ReadOutcome.Available(Unit)
        coEvery { hcRepo.readHrvSamplesPaged(any(), any(), any(), any(), any()) } returns ReadOutcome.Available(Unit)
        coEvery { hcRepo.readStepsRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readStepsRecordsPaged(any(), any(), any(), any()) } returns ReadOutcome.Available(Unit)
        coEvery { hcRepo.readSteps(any(), any(), any()) } returns ReadOutcome.Available(0L)
        coEvery { hcRepo.readDailyStepTotals(any(), any(), any(), any()) } returns ReadOutcome.Available(emptyMap())
        coEvery { hcRepo.readWeightRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readBodyFatRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readBloodPressureRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readOxygenSaturationRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readBodyTemperatureRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
        coEvery { hcRepo.readVo2MaxRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())

        useCase =
            ResyncRangeUseCase(
                settingsRepo = settingsRepo,
                sessionLinkReconciler = sessionLinkReconciler,
                changeSynchronizer = changeSynchronizer,
                selectedSourcePruner = selectedSourcePruner,
                checkpointStore = checkpointStore,
                healthIngestionStore = healthIngestionStore,
                ingestion =
                    ResyncIngestionDependencies(
                        ingestionCoordinator = HealthIngestionCoordinator(hcRepo, healthIngestionStore, staging),
                        stepCountFetcher = StepCountFetcher(hcRepo),
                        staging = staging,
                    ),
                recomputeSupport = DailyRecomputeSupport(
                    scoringRepository,
                    settingsRepo,
                    transactionRunner,
                    clock = FIXED_TEST_CLOCK,
                    dirtyRangeStore = dirtyRangeStore,
                ),
                runtime = ResyncRuntime(
                    Dispatchers.Unconfined,
                    Clock.fixed(Instant.parse("2026-08-31T12:00:00Z"), ZoneId.of("UTC")),
                ),
            )
    }
}
