package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.healthconnect.testutil.FIXED_TEST_CLOCK
import app.readylytics.health.core.model.domain.repository.ReadRetryScope
import app.readylytics.health.core.model.domain.sync.*
import app.readylytics.health.core.scoring.domain.recompute.DailyRecomputeSupport
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.scoring.domain.util.HeartRateFormulas
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionRevokedException
import app.readylytics.health.core.model.domain.repository.HealthConnectRepository
import app.readylytics.health.core.model.domain.repository.ReadOutcome
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import app.readylytics.health.core.model.domain.repository.WalkForwardFatigueContext
import app.readylytics.health.core.model.domain.repository.WalkForwardTrimpContext
import app.readylytics.health.core.model.domain.sync.link.SessionLinkReconciler
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TreeMap
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/**
 * Behavioral characterization of the full historical resync flow. As in [DailySyncUseCaseTest], the
 * data-touching collaborators are real over low-level mocks, preserving the chunk-boundary reach-
 * back, prune→reconcile→walk-forward ordering, step-device, and progress assertions post-extraction.
 */
class ResyncRangeUseCaseTest {
    private val hcRepo = mockk<HealthConnectRepository>(relaxed = true)
    private val healthIngestionStore = mockk<HealthIngestionStore>(relaxed = true)
    private val settingsRepo = mockk<SettingsRepository>(relaxed = true)
    private val scoringRepository = mockk<ScoringRepository>(relaxed = true)
    private val sessionLinkReconciler = mockk<SessionLinkReconciler>(relaxed = true)
    private val changeSynchronizer = mockk<HealthChangeSynchronizer>(relaxed = true)
    private val selectedSourcePruner = mockk<SelectedSourcePruner>(relaxed = true)
    private val checkpointStore = InMemoryResyncCheckpointStore()
    private val transactionRunner = RecordingTransactionRunner()

    // Required (no default) since the final-review fix: production binds RoomScanStagingStore via
    // Hilt, so tests must name their store explicitly rather than inherit a heap-backed default.
    private val staging = FakeScanStagingStore()

    private lateinit var useCase: ResyncRangeUseCase

    @Before
    fun setup() {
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
                ),
                runtime = ResyncRuntime(
                    Dispatchers.Unconfined,
                    Clock.fixed(Instant.parse("2026-08-31T12:00:00Z"), ZoneId.of("UTC")),
                ),
            )
    }

    @Test
    fun `resyncRange first chunk fetches samples from startDate minus 1 to cover cross-midnight sleep`() =
        runTest {
            val zoneId = ZoneId.systemDefault()
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 6, 2)

            val sleepFromSlot = slot<Instant>()
            val hrvFromSlot = slot<Instant>()
            val hrFromSlot = slot<Instant>()
            coEvery {
                hcRepo.readSleepSessions(capture(sleepFromSlot), any(), any())
            } returns ReadOutcome.Available(emptyList())
            coEvery {
                hcRepo.readHrvSamplesPaged(capture(hrvFromSlot), any(), any(), any(), any())
            } returns ReadOutcome.Available(Unit)
            coEvery {
                hcRepo.readHeartRateSamplesPaged(capture(hrFromSlot), any(), any(), any(), any())
            } returns ReadOutcome.Available(Unit)
            useCase.run(startDate, endDate, chunkDays = 30, onProgress = null)

            // The first chunk of resyncRange must reach back one extra day to capture
            // overnight sleep sessions that began the previous evening.
            val reachBackMidnight =
                startDate
                    .minusDays(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
            assertEquals(reachBackMidnight, sleepFromSlot.captured)
            assertEquals(reachBackMidnight, hrvFromSlot.captured)
            assertEquals(reachBackMidnight, hrFromSlot.captured)
        }

    @Test
    fun `resyncRange each chunk fetches samples from previous day to cover cross-midnight sleep`() =
        runTest {
            val zoneId = ZoneId.systemDefault()
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 7, 2)
            val chunkDays = 30

            val hrvFromInstants = mutableListOf<Instant>()
            val hrFromInstants = mutableListOf<Instant>()
            coEvery {
                hcRepo.readHrvSamplesPaged(capture(hrvFromInstants), any(), any(), any(), any())
            } returns ReadOutcome.Available(Unit)
            coEvery {
                hcRepo.readHeartRateSamplesPaged(capture(hrFromInstants), any(), any(), any(), any())
            } returns ReadOutcome.Available(Unit)
            useCase.run(startDate, endDate, chunkDays = chunkDays, onProgress = null)

            val secondChunkStart = startDate.plusDays(chunkDays.toLong())
            val expectedSecondChunkReadStart =
                secondChunkStart
                    .minusDays(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
            assertEquals(expectedSecondChunkReadStart, hrvFromInstants[1])
            assertEquals(expectedSecondChunkReadStart, hrFromInstants[1])
        }

    @Test
    fun `resyncRange caps sleep and workout interval reads to chunk end`() =
        runTest {
            val zoneId = ZoneId.systemDefault()
            val startDate = LocalDate.of(2024, 6, 1)
            val chunkDays = 30
            val firstChunkEnd =
                startDate
                    .plusDays(chunkDays.toLong())
                    .atStartOfDay(zoneId)
                    .toInstant()

            val sleepToInstants = mutableListOf<Instant>()
            val workoutToInstants = mutableListOf<Instant>()
            val hrvToInstants = mutableListOf<Instant>()
            val hrToInstants = mutableListOf<Instant>()
            coEvery {
                hcRepo.readSleepSessions(any(), capture(sleepToInstants), any())
            } returns ReadOutcome.Available(emptyList())
            coEvery {
                hcRepo.readExerciseSessions(any(), capture(workoutToInstants), any(), any())
            } returns ReadOutcome.Available(emptyList())
            coEvery {
                hcRepo.readHrvSamplesPaged(any(), capture(hrvToInstants), any(), any(), any())
            } returns ReadOutcome.Available(Unit)
            coEvery {
                hcRepo.readHeartRateSamplesPaged(any(), capture(hrToInstants), any(), any(), any())
            } returns ReadOutcome.Available(Unit)
            useCase.run(
                startDate = startDate,
                endDate = LocalDate.of(2024, 7, 2),
                chunkDays = chunkDays,
                onProgress = null,
            )

            assertEquals(firstChunkEnd, sleepToInstants[0])
            assertEquals(firstChunkEnd, workoutToInstants[0])
            assertEquals(firstChunkEnd, hrvToInstants[0])
            assertEquals(firstChunkEnd, hrToInstants[0])
        }

    @Test
    fun `resyncRange shrinks the ingest chunk after a Health Connect window timeout, then grows back`() =
        runTest {
            // HC-002: a window that can't be read within its budget must shrink and retry rather
            // than wedge the whole resync in a same-size retry loop. The timeout itself is
            // simulated by throwing HealthConnectWindowTimeoutException directly from the mocked HC
            // read (the real trigger -- HealthIngestionCoordinator's withTimeout expiring -- is
            // covered in isolation by HealthIngestionCoordinatorTimeoutTest); this test's concern is
            // ResyncRangeUseCase's shrink/retry/grow-back policy once that exception occurs.
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 6, 25)
            val chunkDays = 10

            var callCount = 0
            val requestedWindowEnds = mutableListOf<Instant>()
            coEvery { hcRepo.readSleepSessions(any(), capture(requestedWindowEnds), any()) } coAnswers {
                callCount++
                if (callCount == 1) {
                    throw app.readylytics.health.core.model.domain.repository.HealthConnectWindowTimeoutException(
                        windowStart = Instant.EPOCH,
                        windowEnd = Instant.EPOCH,
                        cause = RuntimeException("synthetic timeout for test"),
                    )
                }
                ReadOutcome.Available(emptyList())
            }

            val result = useCase.run(startDate, endDate, chunkDays = chunkDays, onProgress = null)

            assertTrue(result is app.readylytics.health.core.model.domain.model.Result.Success)
            val zoneId = ZoneId.systemDefault()
            val requestedChunkEnds = requestedWindowEnds.map { it.atZone(zoneId).toLocalDate() }
            assertEquals(
                listOf(
                    // Attempt 1 at the full chunk size times out.
                    startDate.plusDays(chunkDays.toLong()),
                    // Retry of the same chunk at half the size succeeds.
                    startDate.plusDays((chunkDays / 2).toLong()),
                    // Next chunk uses the full caller-supplied size again (grown back).
                    startDate.plusDays((chunkDays / 2).toLong()).plusDays(chunkDays.toLong()),
                    endDate.plusDays(1),
                ),
                requestedChunkEnds,
            )
        }

    @Test
    fun `resyncRange filters selected step device using raw step records`() =
        runTest {
            every { settingsRepo.userPreferences } returns
                flowOf(
                    UserPreferences(
                        deviceByDataType = mapOf(HealthDataType.STEPS.name to "Watch"),
                    ),
                )
            useCase.run(
                startDate = LocalDate.of(2024, 6, 1),
                endDate = LocalDate.of(2024, 6, 1),
                chunkDays = 30,
                onProgress = null,
            )

            // HC-005/WP-08/WP-15: steps is read once by HealthIngestionCoordinator.ingestWindow via
            // the paged port (populates the raw step_records table for every device, unfiltered,
            // page-by-page) and once by StepCountFetcher.fetchRange via the unpaged port (the
            // device-filtered daily-total aggregate actually used for scoring) -- two different
            // methods now, each called once, rather than one method called twice.
            coVerify(exactly = 1) { hcRepo.readStepsRecordsPaged(any(), any(), any(), any()) }
            coVerify(exactly = 1) { hcRepo.readStepsRecords(any(), any(), any()) }
            coVerify(exactly = 0) { hcRepo.readSteps(any(), any(), any()) }
        }

    @Test
    fun `resyncRange retries selected step device raw record fetch`() =
        runTest {
            every { settingsRepo.userPreferences } returns
                flowOf(
                    UserPreferences(
                        deviceByDataType = mapOf(HealthDataType.STEPS.name to "Watch"),
                    ),
                )
            var sdkCalls = 0
            // WP-15: ingestion now reads steps via the paged port; StepCountFetcher's selected-
            // device daily-total aggregate still reads the unpaged port. Different methods, but the
            // same shared window ReadRetryScope, so the first ever SDK attempt (ingestion's) still
            // fails once and retries inside that one call before StepCountFetcher's call runs.
            coEvery { hcRepo.readStepsRecordsPaged(any(), any(), any(), any()) } coAnswers {
                val scope = thirdArg<ReadRetryScope>()
                scope.execute("steps page") {
                    sdkCalls++
                    if (sdkCalls == 1) throw java.io.IOException("rate limited")
                    ReadOutcome.Available(Unit)
                }
            }
            coEvery { hcRepo.readStepsRecords(any(), any(), any()) } coAnswers {
                val scope = thirdArg<ReadRetryScope>()
                scope.execute("steps aggregate") {
                    sdkCalls++
                    ReadOutcome.Available(emptyList())
                }
            }

            useCase.run(
                startDate = LocalDate.of(2024, 6, 1),
                endDate = LocalDate.of(2024, 6, 1),
                chunkDays = 30,
                onProgress = null,
            )

            // Two repository reads: ingestion (paged) and the selected-device recompute window
            // (unpaged). The ingestion SDK page retries once inside its supplied scope.
            assertEquals(3, sdkCalls)
            coVerify(exactly = 1) { hcRepo.readStepsRecordsPaged(any(), any(), any(), any()) }
            coVerify(exactly = 1) { hcRepo.readStepsRecords(any(), any(), any()) }
        }

    @Test
    fun `resyncRange writes zero steps for selected device days without raw step records`() =
        runTest {
            every { settingsRepo.userPreferences } returns
                flowOf(
                    UserPreferences(
                        deviceByDataType = mapOf(HealthDataType.STEPS.name to "Watch"),
                    ),
                )
            coEvery { hcRepo.readStepsRecords(any(), any(), any()) } returns ReadOutcome.Available(emptyList())
            val date = LocalDate.of(2024, 6, 1)

            useCase.run(
                startDate = date,
                endDate = date,
                chunkDays = 30,
                onProgress = null,
            )

            coVerify { scoringRepository.computeAndPersistDailySummary(date, 0L, any(), any(), any()) }
        }

    @Test
    fun `resyncRange RECOMPUTE progress reports calendar days not internal chunk counts`() =
        runTest {
            val progress = mutableListOf<Triple<ResyncPhase, Int, Int>>()

            useCase.run(
                startDate = LocalDate.of(2024, 6, 1),
                endDate = LocalDate.of(2024, 6, 3),
                chunkDays = 30,
                onProgress = { phase, current, total ->
                    progress += Triple(phase, current, total)
                },
            )

            val recompute = progress.filter { it.first == ResyncPhase.RECOMPUTE }
            assertEquals(3, recompute.last().second)
            assertEquals(3, recompute.last().third)
            assertTrue(recompute.all { (_, _, total) -> total == 3 })
        }

    @Test
    fun `resyncRange emits phases in order for a fresh run`() =
        runTest {
            val phases = mutableListOf<ResyncPhase>()

            useCase.run(
                startDate = LocalDate.of(2024, 6, 1),
                endDate = LocalDate.of(2024, 6, 3),
                chunkDays = 30,
                onProgress = { phase, _, _ -> phases += phase },
            )

            assertEquals(
                listOf(ResyncPhase.INGEST, ResyncPhase.PRUNE, ResyncPhase.RECONCILE, ResyncPhase.RECOMPUTE),
                phases.distinct(),
            )
        }

    @Test
    fun `resyncRange resuming from a PRUNE checkpoint skips the INGEST phase signal`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 6, 3)
            checkpointStore.value =
                ResyncCheckpoint(
                    startDate = startDate,
                    endDate = endDate,
                    phase = ResyncPhase.PRUNE,
                    nextDate = startDate,
                    selectionHash = "",
                    baselineChangeTokens = mapOf(HealthDataType.STEPS to "token"),
                    runIdentity =
                        app.readylytics.health.core.model.domain.sync.HistoricalRunIdentity.create(
                            runId = "test-run",
                            mode = app.readylytics.health.core.model.domain.sync.HistoricalRunIdentity.MODE_FULL_INGEST,
                            startDate = startDate,
                            endDate = endDate,
                            zoneId = java.time.ZoneId.systemDefault(),
                            prefs = app.readylytics.health.core.model.data.preferences.UserPreferences(),
                            startedAtEpochMs = 1000L,
                        ),
                )
            val phases = mutableListOf<ResyncPhase>()

            useCase.run(startDate, endDate, chunkDays = 30, onProgress = { phase, _, _ -> phases += phase })

            assertEquals(
                listOf(ResyncPhase.PRUNE, ResyncPhase.RECONCILE, ResyncPhase.RECOMPUTE),
                phases.distinct(),
            )
        }

    @Test
    fun `resyncRange clears frozen baselines only for requested range before walk-forward recompute`() =
        runTest {
            val zoneId = ZoneId.systemDefault()
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 6, 3)

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            coVerifyOrder {
                healthIngestionStore.clearFrozenBaselines(startDate, endDate.plusDays(1), zoneId)
                scoringRepository.computeAndPersistDailySummary(startDate, any(), any(), any(), any())
                scoringRepository.computeAndPersistDailySummary(
                    startDate.plusDays(1),
                    any(),
                    any(),
                    any(),
                    any())
                scoringRepository.computeAndPersistDailySummary(endDate, any(), any(), any(), any())
            }
        }

    @Test
    fun `skipIngestAndPrune recomputes from Room without Health Connect and preserves steps`() =
        runTest {
            // SCORE-007: a settings-driven recompute-only pass must never re-read Health Connect
            // or prune, only rebuild session-linking and scores from already-stored raw data.
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 6, 2)
            val stepOverrides = mutableListOf<Long?>()
            coEvery {
                scoringRepository.computeAndPersistDailySummary(
                    any(),
                    captureNullable(stepOverrides),
                    any(),
                    any(),
                    any())
            } returns Unit

            useCase.run(
                startDate = startDate,
                endDate = endDate,
                chunkDays = 30,
                onProgress = null,
                skipIngestAndPrune = true,
            )

            assertEquals(listOf(null, null), stepOverrides)
            coVerify(exactly = 0) { hcRepo.readDailyStepTotals(any(), any(), any(), any()) }
            coVerify(exactly = 0) { hcRepo.readSteps(any(), any(), any()) }
            coVerify(exactly = 0) { hcRepo.readStepsRecords(any(), any(), any()) }
            coVerify(exactly = 0) { hcRepo.readStepsRecordsPaged(any(), any(), any(), any()) }
            coVerify(exactly = 0) { hcRepo.readSleepSessions(any(), any(), any()) }
            coVerify(exactly = 0) { hcRepo.readHeartRateSamplesPaged(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { hcRepo.readHrvSamplesPaged(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { selectedSourcePruner.prune(any(), any(), any(), any()) }
            coVerify(exactly = 0) { changeSynchronizer.captureChangesTokens() }
            coVerify(exactly = 0) { changeSynchronizer.applyPendingChanges() }
            coVerify(exactly = 0) { changeSynchronizer.commitTokens(any(), any()) }
            coVerify(exactly = 1) { sessionLinkReconciler.reconcile(any(), any(), any()) }
            coVerify(exactly = 2) {
                scoringRepository.computeAndPersistDailySummary(any(), null, any(), any(), any())
            }
        }

    @Test
    fun `resyncRange shares one preferences snapshot across every recomputed day`() =
        runTest {
            // Each independent read of settingsRepo.userPreferences returns a distinct value here,
            // simulating a preference change mid-resync. SCORE-004 requires the walk-forward to
            // recompute every day from the single snapshot taken at the start of run(), never a
            // fresh per-day read, so every day's captured prefs argument must be identical.
            var accessCount = 0
            every { settingsRepo.userPreferences } answers {
                accessCount++
                flowOf(UserPreferences(scoringZoneId = "snapshot-$accessCount"))
            }
            val capturedPrefs = mutableListOf<UserPreferences>()
            coEvery {
                scoringRepository.computeAndPersistDailySummary(
                    any(),
                    any(),
                    capture(capturedPrefs),
                    any(),
                    any())
            } returns Unit

            useCase.run(
                startDate = LocalDate.of(2024, 6, 1),
                endDate = LocalDate.of(2024, 6, 3),
                chunkDays = 30,
                onProgress = null,
            )

            assertEquals(3, capturedPrefs.size)
            assertEquals(1, capturedPrefs.distinct().size)
        }

    @Test
    fun `resyncRange calls SelectedSourcePruner after ingestion and before session linkage reconciliation`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 6, 3)

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            coVerifyOrder {
                selectedSourcePruner.prune(startDate, endDate, any(), any())
                sessionLinkReconciler.reconcile(any(), any(), any())
                scoringRepository.computeAndPersistDailySummary(startDate, any(), any(), any(), any())
            }
        }

    @Test
    fun `resyncRange collects range telemetry before and after ingest and prune`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = LocalDate.of(2024, 6, 1)

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            // Each range count is called 3 times: baseline, after ingest, and after prune.
            coVerify(exactly = 3) { healthIngestionStore.countHeartRateInRange(any(), any()) }
            coVerify(exactly = 3) { healthIngestionStore.countHrvInRange(any(), any()) }
            coVerify(exactly = 3) { healthIngestionStore.countSleepSessionsInRange(any(), any()) }
            coVerify(exactly = 3) { healthIngestionStore.countWorkoutsInRange(any(), any()) }
        }

    @Test
    fun `resyncRange preserves permission revoked exception and diagnostic context`() =
        runTest {
            val expected =
                HealthConnectPermissionRevokedException(
                    cause = SecurityException("READ_HEART_RATE denied"),
                    operation = "read",
                    recordType = "HeartRateRecord",
                )
            coEvery { hcRepo.readHeartRateSamplesPaged(any(), any(), any(), any(), any()) } throws expected

            val actual =
                assertFailsWith<HealthConnectPermissionRevokedException> {
                    useCase.run(
                        startDate = LocalDate.of(2024, 6, 1),
                        endDate = LocalDate.of(2024, 6, 1),
                        chunkDays = 30,
                        onProgress = null,
                    )
                }

            assertSame(expected, actual)
            assertTrue(actual.message.orEmpty().contains("operation=read"))
            assertTrue(actual.message.orEmpty().contains("recordType=HeartRateRecord"))
            assertTrue(actual.message.orEmpty().contains("READ_HEART_RATE denied"))
        }

    @Test
    fun `recompute opens one transaction per day`() =
        runTest {
            // 65 days => 65 per-day transactions: bounded so a kill or failure leaves previously
            // calculated days committed and avoids holding the database writer lock for 30 days.
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64)

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            assertEquals(65, transactionRunner.transactionCount)
            assertEquals(1, transactionRunner.maxDepth)
        }

    @Test
    fun `recompute checkpoints only after a chunk transaction commits`() =
        runTest {
            // A checkpoint saved inside the transaction would record days as done that a rollback
            // then discarded, so a resumed run would skip them.
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64)
            val depthAtCheckpoint = mutableListOf<Int>()
            checkpointStore.onSave = { depthAtCheckpoint += transactionRunner.openDepth }

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            assertTrue(depthAtCheckpoint.all { it == 0 })
        }

    @Test
    fun `a failing day rolls back only its own chunk and leaves the prior checkpoint`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64)
            // Day 35 is in chunk 2 (days 31..60); chunk 1 (days 1..30) must already be committed
            // and checkpointed at nextDate = startDate + 30.
            coEvery {
                scoringRepository.computeAndPersistDailySummary(
                    startDate.plusDays(34),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            } throws IllegalStateException("scoring failed")

            val result =
                useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            assertEquals(false, result.isSuccess)
            assertEquals(35, transactionRunner.transactionCount)
            assertEquals(ResyncPhase.RECOMPUTE, checkpointStore.value?.phase)
            assertEquals(startDate.plusDays(30), checkpointStore.value?.nextDate)
            coVerify(exactly = 0) { changeSynchronizer.commitTokens(any(), any()) }
        }

    @Test
    fun `resyncRange fetches and supplies WalkForwardFatigueContext for each recompute chunk`() =
        runTest {
            val startDate = LocalDate.of(2024, 6, 1)
            val endDate = startDate.plusDays(64) // 3 chunks: 30, 30, 5

            useCase.run(startDate = startDate, endDate = endDate, chunkDays = 30, onProgress = null)

            coVerify(exactly = 1) {
                scoringRepository.fetchWalkForwardFatigueContext(any(), any(), any(), any())
            }
            coVerify(exactly = 65) {
                scoringRepository.computeAndPersistDailySummary(any(), any(), any(), any(), any())
            }
        }

    @Test
    fun `snapshot identity is unified across resync and direct producers`() =
        runTest {
            val startDate = LocalDate.of(2026, 3, 1)
            val endDate = LocalDate.of(2026, 3, 28)

            for (autoMaxHr in listOf(true, false)) {
                for (age in 18..90) {
                    val basePrefs =
                        UserPreferences(
                            age = age,
                            autoCalculateMaxHr = autoMaxHr,
                            maxHeartRate = 190,
                        )
                    every { settingsRepo.userPreferences } returns flowOf(basePrefs)

                    val (requestedRun, prefs) =
                        useCase.prepareRequestedRun(
                            startDate = startDate,
                            endDate = endDate,
                            skipIngestAndPrune = false,
                            requestedRunId = "test-run",
                        )

                    val expectedSnapshotId = HistoricalRunIdentity.computeSnapshotId(prefs)
                    val createdRun =
                        HistoricalRunIdentity.create(
                            runId = "test-run",
                            mode = HistoricalRunIdentity.MODE_FULL_INGEST,
                            startDate = startDate,
                            endDate = endDate,
                            zoneId = prefs.scoringZone(),
                            prefs = prefs,
                            startedAtEpochMs = 1000L,
                        )

                    assertEquals(
                        "Mismatch for age=$age, autoMaxHr=$autoMaxHr",
                        expectedSnapshotId,
                        requestedRun.scoringSnapshotId,
                    )
                    assertEquals(
                        "Created run snapshot mismatch for age=$age, autoMaxHr=$autoMaxHr",
                        expectedSnapshotId,
                        createdRun.scoringSnapshotId,
                    )
                }
            }
        }

    @Test
    fun `ResyncRangeUseCase source contains no duplicate Tanaka arithmetic`() {
        val pkgPath = "app/readylytics/health/core/healthconnect/domain/sync"
        val relPath = "src/main/kotlin/$pkgPath/ResyncRangeUseCase.kt"
        val candidatePaths =
            listOf(
                File(relPath),
                File("core/healthconnect", relPath),
                File("../core/healthconnect", relPath),
            )
        val sourceFile =
            candidatePaths.firstOrNull { it.exists() }
                ?: error("ResyncRangeUseCase.kt source not found in candidate paths: $candidatePaths")
        val source = sourceFile.readText()
        assertFalse(
            "ResyncRangeUseCase should not contain Tanaka base 208",
            source.contains("208"),
        )
        assertFalse(
            "ResyncRangeUseCase should not contain Tanaka factor 0.7",
            source.contains("0.7"),
        )
    }
}
