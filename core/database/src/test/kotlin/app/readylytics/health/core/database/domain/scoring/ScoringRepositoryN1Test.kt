package app.readylytics.health.core.database.domain.scoring
import app.readylytics.health.core.database.testutil.nightHeartRateCalculatorsForTest
import app.readylytics.health.core.database.data.repository.BodyMetricsDataLoader
import app.readylytics.health.core.database.data.repository.ScoringDayDataLoader
import app.readylytics.health.core.database.data.repository.ScoringHeartRateDataLoader
import app.readylytics.health.core.database.data.repository.ScoringHistoryRepositoryImpl
import app.readylytics.health.core.database.data.repository.ScoringSeriesLoader
import app.readylytics.health.core.database.testutil.ScoringTestLoaders
import app.readylytics.health.core.database.testutil.ScoringTestUseCases
import app.readylytics.health.core.database.testutil.createScoringHistoryRepositoryForTest
import app.readylytics.health.core.database.testutil.createScoringRepositoryForTest
import app.readylytics.health.core.databaseschema.data.local.dao.BloodPressureRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.BodyFatRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.BodyTemperatureRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.HeartRateDao
import app.readylytics.health.core.databaseschema.data.local.dao.HrvDao
import app.readylytics.health.core.databaseschema.data.local.dao.MinuteBucketDao
import app.readylytics.health.core.databaseschema.data.local.dao.OxygenSaturationRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.SleepHrRawSummary
import app.readylytics.health.core.databaseschema.data.local.dao.SleepHrSample
import app.readylytics.health.core.databaseschema.data.local.dao.SleepSessionDao
import app.readylytics.health.core.databaseschema.data.local.dao.Vo2MaxRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.WeightRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.WorkoutDao
import app.readylytics.health.core.databaseschema.data.local.entity.DailySummaryEntity
import app.readylytics.health.core.databaseschema.data.local.entity.HeartRateRecordEntity
import app.readylytics.health.core.databaseschema.data.local.entity.SleepSessionEntity
import app.readylytics.health.core.model.data.preferences.Gender
import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.model.RecordType
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.model.domain.security.EncryptionManager
import app.readylytics.health.core.scoring.domain.dailysummary.ReadinessSummaryCoordinator
import app.readylytics.health.core.scoring.domain.scoring.AssembleDailySummaryUseCase
import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.BuildLoadSeriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.CompositeScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.ComputeDailyTrimpUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeSleepMetricsUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeTrainingReadinessUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeWorkoutTrimpUseCase
import app.readylytics.health.core.scoring.domain.scoring.ResolveDailyBaselinesUseCase
import app.readylytics.health.core.scoring.domain.scoring.ScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.ScoringConfigFactory
import app.readylytics.health.core.scoring.domain.scoring.SleepMetricsCollaborators
import app.readylytics.health.core.scoring.domain.scoring.sleep.CurrentNightHrvResolver
import app.readylytics.health.core.scoring.domain.scoring.sleep.HrCoverageValidator
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepModifierResolver
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepNadirAnalyzer
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepingHrCalculator
import app.readylytics.health.core.scoring.domain.scoring.strategies.LoadScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.RasScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.SleepScoringStrategy
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class ScoringRepositoryN1Test {
    private val heartRateDao: HeartRateDao = mockk()
    private val sleepSessionDao: SleepSessionDao = mockk()
    private val hrvDao: HrvDao = mockk()
    private val workoutDao: WorkoutDao = mockk()
    private val dailySummaryDao: DailySummaryDao = mockk()
    private val settingsRepo: SettingsRepository = mockk()
    private val scoringCalculator: ScoringCalculator =
        CompositeScoringCalculator(
            SleepScoringStrategy(LoadScoringStrategy()),
            RasScoringStrategy(),
            LoadScoringStrategy(),
        )
    private val weightRecordDao: WeightRecordDao = mockk()
    private val bodyFatRecordDao: BodyFatRecordDao = mockk()
    private val bloodPressureRecordDao: BloodPressureRecordDao = mockk()
    private val minuteBucketDao: MinuteBucketDao = mockk(relaxed = true)
    private lateinit var repo: ScoringRepository
    private val computeWorkoutTrimpUseCase: ComputeWorkoutTrimpUseCase = spyk(ComputeWorkoutTrimpUseCase())

    private val today = LocalDate.of(2026, 8, 27)
    private val todayMidnight =
        today
            .atStartOfDay(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun makeSleepSession(
        id: String,
        offsetDays: Int,
    ) = SleepSessionEntity(
        id = id,
        startTime = todayMidnight - offsetDays.toLong() * 86_400_000L - 8 * 3_600_000L,
        endTime = todayMidnight - offsetDays.toLong() * 86_400_000L + 1_800_000L,
        durationMinutes = 450,
        efficiency = 85f,
        deepSleepMinutes = 90,
        remSleepMinutes = 90,
        lightSleepMinutes = 210,
        awakeMinutes = 15,
        deviceName = "TestDevice",
    )

    @Before
    fun setUp() {
        every { settingsRepo.userPreferences } returns
            MutableStateFlow(UserPreferences(physiologyProfile = PhysiologyProfile.ACTIVE))
        stubBodyMetrics()
        stubSleepSessions()
        stubWorkouts()
        stubHrv()
        stubHeartRate()
        stubDailySummaries()
        repo = createRepository()
    }

    private fun stubBodyMetrics() {
        coEvery { weightRecordDao.getLatestUpTo(any()) } returns null
        coEvery { bodyFatRecordDao.getLatestUpTo(any()) } returns null
        coEvery { bloodPressureRecordDao.getLatestUpTo(any()) } returns null
    }

    private fun stubSleepSessions() {
        coEvery { sleepSessionDao.countSince(any()) } returns 10
        val historicSessions = (1..9).map { makeSleepSession("historic_$it", it) }
        val todaySession = makeSleepSession("today", 0)
        coEvery { sleepSessionDao.getSessionEndingInRange(any(), any()) } returns todaySession
        coEvery { sleepSessionDao.getOverlapping(any(), any()) } returns emptyList()
        coEvery { sleepSessionDao.getSince(any()) } returns historicSessions + todaySession
        coEvery { sleepSessionDao.getBetween(any(), any()) } returns historicSessions + todaySession
    }

    private fun stubWorkouts() {
        // SCORE-001: computeDailySummary now writes modelTrimp back onto touched workout rows.
        coEvery { workoutDao.upsertAll(any()) } returns Unit
        coEvery { workoutDao.getTrimpPoints(any(), any()) } returns emptyList()
        coEvery { workoutDao.getTotalTrimp(any(), any()) } returns 0f
        coEvery { workoutDao.getTotalDurationMinutes(any(), any()) } returns 0
        coEvery { workoutDao.getWeightedAvgHr(any(), any()) } returns 0f
        coEvery { workoutDao.getWorkoutsInRange(any(), any()) } returns emptyList()
        // WP-27: single-day residual-fatigue fallback reads the same series via its own query.
        coEvery { workoutDao.getCanonicalFatigueInputsThrough(any()) } returns emptyList()
        coEvery { workoutDao.getCanonicalFatigueSeed(any()) } returns emptyList()
        coEvery { workoutDao.countUnbackfilledThrough(any(), any()) } returns 0
    }

    private fun stubHrv() {
        coEvery { hrvDao.getSleepRmssdValues(any()) } returns listOf(60f, 60f, 60f)
        coEvery { hrvDao.getSleepRmssdValuesSince(any(), any()) } returns listOf(60f, 60f, 60f)
        coEvery { hrvDao.getSleepRmssdForSession(any()) } returns listOf(60f, 60f)
        coEvery { hrvDao.getRmssdInTimeRange(any(), any()) } returns listOf(60f, 60f)
        coEvery { hrvDao.getSleepRmssdValuesForSessions(any()) } returns listOf(60f, 60f, 60f)
        coEvery { hrvDao.getSleepRmssdForSessionsMap(any()) } returns emptyMap()
    }

    private fun stubHeartRate() {
        coEvery { heartRateDao.getAvgSleepHrPerSession(any()) } returns listOf(55, 55, 55)
        coEvery { heartRateDao.getAvgSleepHr(any()) } returns 55
        coEvery { heartRateDao.getAvgSleepHrForSessions(any()) } returns emptyMap()
        coEvery { heartRateDao.getVisibleMinHrInRange(any(), any()) } returns 50
        coEvery { heartRateDao.getVisibleByTimeRange(any(), any()) } returns emptyList()
        // DB-001: exercise-HR fetch now uses SQL-filtered getByTypeAndTimeRange instead of
        // getByTimeRange + Kotlin filter
        coEvery { heartRateDao.getVisibleByTypeAndTimeRange(any(), any(), any()) } returns emptyList()
        // PERF-006/WP-21: everyday-HR load now reads SQL-bucketed rows instead of raw getByTimeRange rows.
        coEvery { heartRateDao.getVisibleMinuteBuckets(any(), any()) } returns emptyList()
        coEvery { heartRateDao.getMinHrTimestamp(any()) } returns null
        coEvery { heartRateDao.getSleepHrSampleCount(any()) } returns 300
        coEvery { heartRateDao.getSleepHrSampleAtOffset(any(), any()) } returns 50
        coEvery { heartRateDao.getVisibleSleepHrSamplesForSession(any()) } returns listOf(48, 50, 52, 54, 56, 58, 60)
        coEvery { heartRateDao.getSleepHrSamplesForSessions(any()) } returns emptyList()
        coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) } returns emptyList()
        coEvery { heartRateDao.getVisibleSleepHrSummaryForSessions(any()) } returns emptyList()
    }

    private fun stubDailySummaries() {
        coEvery { dailySummaryDao.getByDate(any()) } returns null
        coEvery { dailySummaryDao.getByDates(any()) } returns emptyList()
        coEvery { dailySummaryDao.getEverydayTrimpPoints(any(), any()) } returns emptyList()
        coEvery { dailySummaryDao.upsert(any()) } returns Unit
    }

    private fun createRepository(): ScoringRepository {
        val scoringHistoryRepository =
            createScoringHistoryRepositoryForTest(
                heartRateDao,
                hrvDao,
                sleepSessionDao,
                dailySummaryDao,
                minuteBucketDao,
            )
        val baselineComputer = BaselineComputer(scoringHistoryRepository, scoringCalculator)
        val scoringConfigFactory = ScoringConfigFactory()
        val computeSleepMetricsUseCase =
            createSleepMetricsUseCase(scoringHistoryRepository, baselineComputer, scoringConfigFactory)
        val dataLoader = ScoringDayDataLoader(workoutDao, sleepSessionDao, dailySummaryDao)
        val seriesLoader = ScoringSeriesLoader(workoutDao, dailySummaryDao)
        val heartRateDataLoader = ScoringHeartRateDataLoader(heartRateDao, minuteBucketDao)
        val buildLoadSeriesUseCase = BuildLoadSeriesUseCase(scoringCalculator)
        val resolveDailyBaselinesUseCase = ResolveDailyBaselinesUseCase(baselineComputer)
        val assembleDailySummaryUseCase = AssembleDailySummaryUseCase()
        val readinessSummaryCoordinator =
            ReadinessSummaryCoordinator(
                dataLoader = dataLoader,
                seriesLoader = seriesLoader,
                scoringHistoryRepository = scoringHistoryRepository,
                baselineComputer = baselineComputer,
                buildLoadSeriesUseCase = buildLoadSeriesUseCase,
                computeSleepMetricsUseCase = computeSleepMetricsUseCase,
                resolveDailyBaselinesUseCase = resolveDailyBaselinesUseCase,
                assembleDailySummaryUseCase = assembleDailySummaryUseCase,
                nightHeartRates = nightHeartRateCalculatorsForTest(scoringHistoryRepository),
            )

        return createScoringRepositoryForTest(
            loaders = ScoringTestLoaders(
                dataLoader = dataLoader,
                bodyMetricsDataLoader = createBodyMetricsDataLoader(),
                seriesLoader = seriesLoader,
                heartRateDataLoader = heartRateDataLoader,
            ),
            useCases = ScoringTestUseCases(
                computeDailyTrimp = ComputeDailyTrimpUseCase(computeWorkoutTrimpUseCase),
                resolveDailyBaselines = resolveDailyBaselinesUseCase,
                computeTrainingReadiness = ComputeTrainingReadinessUseCase(scoringCalculator),
            ),
            settingsRepo = settingsRepo,
            baselineComputer = baselineComputer,
            scoringConfigFactory = scoringConfigFactory,
            scoringHistoryRepository = scoringHistoryRepository,
            readinessSummaryCoordinator = readinessSummaryCoordinator,
        )
    }

    private fun createBodyMetricsDataLoader() =
        BodyMetricsDataLoader(
            weightRecordDao,
            bodyFatRecordDao,
            bloodPressureRecordDao,
            mockk<OxygenSaturationRecordDao>(relaxed = true),
            mockk<BodyTemperatureRecordDao>(relaxed = true),
            mockk<Vo2MaxRecordDao>(relaxed = true),
        )

    private fun createSleepMetricsUseCase(
        scoringHistoryRepository: ScoringHistoryRepositoryImpl,
        baselineComputer: BaselineComputer,
        scoringConfigFactory: ScoringConfigFactory,
    ): ComputeSleepMetricsUseCase {
        val encryptionManager = mockk<EncryptionManager>(relaxed = true)
        val hrvResolver = CurrentNightHrvResolver(scoringHistoryRepository)
        val sleepingHrCalculator = SleepingHrCalculator(scoringHistoryRepository)
        val nadirAnalyzer = SleepNadirAnalyzer(scoringCalculator)
        val coverageValidator = HrCoverageValidator()
        val sleepModifierResolver = mockk<SleepModifierResolver>()
        coEvery { sleepModifierResolver.resolve(any(), any(), any(), any()) } returns
            app.readylytics.health.core.scoring.domain.scoring.sleep.SleepModifiers(null, null)
        return ComputeSleepMetricsUseCase(
            SleepMetricsCollaborators(
                baselineComputer,
                scoringHistoryRepository,
                scoringCalculator,
                scoringConfigFactory,
                encryptionManager,
                hrvResolver,
                sleepingHrCalculator,
                nadirAnalyzer,
                coverageValidator,
                sleepModifierResolver,
            ),
        )
    }

    private fun profilePreferences(
        profile: PhysiologyProfile,
        rasScalingFactor: Float,
    ) = UserPreferences(
        physiologyProfile = profile,
        rasScalingFactor = rasScalingFactor,
        maxHeartRate = 190,
        age = 30,
        gender = Gender.fromString("Male"),
    )

    @Test
    fun `profile differentiation produces different RAS gains`() =
        runTest {
            val dayMidnight = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val nextDayMidnight =
                today
                    .plusDays(1)
                    .atStartOfDay(java.time.ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()

            val workout =
                app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity(
                    id = "w1",
                    startTime = dayMidnight + 3600000,
                    endTime = dayMidnight + 7200000,
                    exerciseType = "RUN",
                    durationMinutes = 60,
                    zone1Minutes = 0f,
                    zone2Minutes = 0f,
                    zone3Minutes = 0f,
                    zone4Minutes = 60f,
                    zone5Minutes = 0f,
                    trimp = 100f,
                    avgHr = 150f,
                )
            coEvery { workoutDao.getWorkoutsInRange(dayMidnight, nextDayMidnight) } returns listOf(workout)
            coEvery { workoutDao.getByIds(listOf(workout.id)) } returns listOf(workout)

            val samples =
                (0 until 60).map { i ->
                    app.readylytics.health.core.databaseschema.data.local.entity.HeartRateRecordEntity(
                        sourceRecordRef = i.toLong() + 1,
                        timestampMs = workout.startTime + i * 60000L,
                        beatsPerMinute = 150,
                        recordType = "EXERCISE",
                        sessionId = "w1",
                    )
                }
            // DB-001: exercise-HR fetch now uses getByTypeAndTimeRange instead of getByTimeRange
            coEvery { heartRateDao.getVisibleByTypeAndTimeRange("EXERCISE", any(), any()) } returns samples

            val capturedSummaries = mutableListOf<DailySummaryEntity>()
            coEvery { dailySummaryDao.upsert(capture(capturedSummaries)) } returns Unit

            // Profile: ATHLETE (SF=0.15)
            every { settingsRepo.userPreferences } returns
                MutableStateFlow(profilePreferences(PhysiologyProfile.ATHLETE, rasScalingFactor = 0.15f))
            repo.computeAndPersistDailySummary(today)

            // Profile: SEDENTARY (SF=0.25)
            every { settingsRepo.userPreferences } returns
                MutableStateFlow(profilePreferences(PhysiologyProfile.SEDENTARY, rasScalingFactor = 0.25f))
            repo.computeAndPersistDailySummary(today)

            coVerify(exactly = 2) { dailySummaryDao.upsert(any()) }
            val athleteRas = capturedSummaries[0].rasWorkoutOnly ?: 0f
            val sedentaryRas = capturedSummaries[1].rasWorkoutOnly ?: 0f
            assert(athleteRas < sedentaryRas) {
                "Athlete ($athleteRas) should earn fewer points than Sedentary ($sedentaryRas)"
            }
        }

    @Test
    fun `baseline calculation excludes invalid nights`() =
        runTest {
            val validSession = makeSleepSession("valid", 1)
            val shortSession = makeSleepSession("short", 2).copy(durationMinutes = 120) // 2h < 4h threshold
            val sessions = listOf(validSession, shortSession)
            coEvery { sleepSessionDao.getSince(any()) } returns sessions
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns sessions

            coEvery { hrvDao.getSleepRmssdForSessionsMap(any()) } returns
                mapOf("valid" to listOf(60f), "short" to listOf(60f))
            coEvery { heartRateDao.getAvgSleepHrForSessions(any()) } returns
                mapOf("valid" to 55, "short" to 55)

            repo.computeAndPersistDailySummary(today)

            // Batch path fetches both sessions once, then filters invalid nights in memory.
            coVerify { hrvDao.getSleepRmssdForSessionsMap(match { it.containsAll(listOf("valid", "short")) }) }
            coVerify {
                heartRateDao.getVisibleSleepHrProjectionForSessions(
                    match { it.containsAll(listOf("valid", "short")) },
                )
            }
        }

    @Test
    fun `timezone jump suppresses late nadir penalty`() =
        runTest {
            val todaySession =
                makeSleepSession("today", 0).copy(
                    startZoneOffsetSeconds = 3600, // UTC+1
                    endZoneOffsetSeconds = 3600,
                )
            val prevSession =
                makeSleepSession("prev", 1).copy(
                    startZoneOffsetSeconds = -18000, // UTC-5
                    endZoneOffsetSeconds = -18000,
                )
            coEvery { sleepSessionDao.getSessionEndingInRange(any(), any()) } returns todaySession
            coEvery { sleepSessionDao.getSince(any()) } returns listOf(todaySession, prevSession)
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns listOf(todaySession, prevSession)

            val sessionDurationMs = todaySession.durationMinutes * 60 * 1000L
            val lateNadirTs = todaySession.startTime + (sessionDurationMs * 0.8).toLong()
            coEvery { heartRateDao.getMinHrTimestamp("today") } returns lateNadirTs

            val summarySlot = io.mockk.slot<DailySummaryEntity>()
            coEvery { dailySummaryDao.upsert(capture(summarySlot)) } returns Unit

            repo.computeAndPersistDailySummary(today)

            val flags = summarySlot.captured.recoveryFlags ?: ""
            assert(!flags.contains("NADIR_DELAYED")) {
                "NADIR_DELAYED should be suppressed during travel, but found in flags: $flags"
            }
        }

    @Test
    fun `batch fetch replaces per-session getMinHrInRange calls`() =
        runTest {
            repo.computeAndPersistDailySummary(today)
            // One SQL-bucketed HR fetch for everyday-HR load (PERF-006/WP-21), one or more
            // projection batches for sleep-baseline math.
            coVerify(atLeast = 1) { heartRateDao.getVisibleMinuteBuckets(any(), any()) }
            coVerify(atLeast = 1) { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) }
            coVerify(exactly = 0) { heartRateDao.getVisibleMinHrInRange(any(), any()) }
        }

    @Test
    fun `baseline validation uses bulk-fetch DAO methods instead of per-session calls`() =
        runTest {
            val sessions = (1..5).map { makeSleepSession("s$it", it) }
            coEvery { sleepSessionDao.getSince(any()) } returns sessions
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns sessions
            coEvery { hrvDao.getSleepRmssdForSessionsMap(any()) } returns sessions.associate { it.id to listOf(60f) }
            coEvery { heartRateDao.getAvgSleepHrForSessions(any()) } returns sessions.associate { it.id to 55 }
            coEvery {
                heartRateDao.getVisibleSleepHrSummaryForSessions(any())
            } returns sessions.map { SleepHrRawSummary(it.id, 55L * 10, 10) }

            repo.computeAndPersistDailySummary(today)

            coVerify(atLeast = 1) { hrvDao.getSleepRmssdForSessionsMap(any()) }
            coVerify(atLeast = 1) { heartRateDao.getVisibleSleepHrProjectionForSessions(any()) }
            coVerify(exactly = 1) { hrvDao.getSleepRmssdForSession(any()) }
            coVerify(exactly = 0) { heartRateDao.getAvgSleepHr(any()) }
        }

    @Test
    fun `result is persisted exactly once`() =
        runTest {
            repo.computeAndPersistDailySummary(today)
            coVerify(exactly = 1) { dailySummaryDao.upsert(any<DailySummaryEntity>()) }
        }

    @Test
    fun `training readiness projections reuse each workouts single TRIMP calculation`() =
        runTest {
            val workout =
                app.readylytics.health.core.databaseschema.data.local.entity.WorkoutRecordEntity(
                    id = "single-trimp",
                    startTime = todayMidnight + 3_600_000L,
                    endTime = todayMidnight + 7_200_000L,
                    exerciseType = "RUN",
                    durationMinutes = 60,
                    zone1Minutes = 0f,
                    zone2Minutes = 0f,
                    zone3Minutes = 30f,
                    zone4Minutes = 30f,
                    zone5Minutes = 0f,
                    trimp = 100f,
                    avgHr = 150f,
                )
            coEvery { workoutDao.getWorkoutsInRange(any(), any()) } returns listOf(workout)
            coEvery { workoutDao.getByIds(listOf(workout.id)) } returns listOf(workout)
            coEvery {
                heartRateDao.getVisibleByTypeAndTimeRange(RecordType.EXERCISE.name, any(), any())
            } returns
                listOf(
                    HeartRateRecordEntity(
                        sourceRecordRef = 1L,
                        timestampMs = todayMidnight + 4_000_000L,
                        beatsPerMinute = 150,
                        recordType = RecordType.EXERCISE.name,
                        sessionId = "single-trimp",
                    ),
                )

            repo.computeAndPersistDailySummary(today)

            verify(exactly = 1) {
                computeWorkoutTrimpUseCase.execute(any(), any(), any(), any(), any(), any(), any())
            }
        }

    @Test
    fun `is persisted even when insufficient sessions for calibration`() =
        runTest {
            coEvery { sleepSessionDao.countSince(any()) } returns 3
            repo.computeAndPersistDailySummary(today)
            coVerify(exactly = 1) { dailySummaryDao.upsert(any()) }
        }

    @Test
    fun `day 1 baseline initialization matches daily values`() =
        runTest {
            val todaySession = makeSleepSession("today", 0)

            // Day 1 setup: only 1 session exists
            coEvery { sleepSessionDao.getSessionEndingInRange(any(), any()) } returns todaySession
            coEvery { sleepSessionDao.getSince(any()) } returns listOf(todaySession)
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns listOf(todaySession)
            coEvery { sleepSessionDao.countSince(any()) } returns 1

            // Mock 10 heart rate samples of 53 bpm to satisfy minimum size requirement of 10
            val hrSamples = (1..10).map { SleepHrSample("today", 53) }
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(listOf("today")) } returns hrSamples

            // For daily average RHR calculation (avgRhr)
            coEvery { heartRateDao.getVisibleSleepHrSamplesForSession("today") } returns (1..10).map { 53 }

            coEvery { heartRateDao.getVisibleByTimeRange(any(), any()) } returns
                (-10 until 0).map { minute ->
                    HeartRateRecordEntity(
                        sourceRecordRef = 1L,
                        timestampMs = todaySession.endTime + minute * 60_000L,
                        beatsPerMinute = 58,
                        recordType = RecordType.SLEEP.name,
                    )
                }

            // Mock 1 HRV sample of 32 ms
            coEvery { hrvDao.getSleepRmssdForSessionsMap(listOf("today")) } returns mapOf("today" to listOf(32f))
            coEvery { hrvDao.getSleepRmssdForSession("today") } returns listOf(32f)

            val summarySlot = io.mockk.slot<DailySummaryEntity>()
            coEvery { dailySummaryDao.upsert(capture(summarySlot)) } returns Unit

            repo.computeAndPersistDailySummary(today)

            val result = summarySlot.captured
            kotlin.test.assertEquals(58f, result.rhrBpm, "RHR baseline should match daily values on Day 1")
            kotlin.test.assertEquals(
                53f,
                result.sleepingHrBaselineBpm,
                "Sleeping HR baseline should match daily values on Day 1",
            )
            kotlin.test.assertEquals(32, result.hrvBaseline, "HRV baseline should match daily values on Day 1")
        }

    @Test
    fun `HRV baseline is stable across multiple identical calculations`() =
        runTest {
            val todaySession = makeSleepSession("today", 0)

            coEvery { sleepSessionDao.getSessionEndingInRange(any(), any()) } returns todaySession
            coEvery { sleepSessionDao.getSince(any()) } returns listOf(todaySession)
            coEvery { sleepSessionDao.getBetween(any(), any()) } returns listOf(todaySession)
            coEvery { sleepSessionDao.countSince(any()) } returns 1

            val hrSamples = (1..10).map { SleepHrSample("today", 53) }
            coEvery { heartRateDao.getVisibleSleepHrProjectionForSessions(listOf("today")) } returns hrSamples
            coEvery { heartRateDao.getVisibleSleepHrSamplesForSession("today") } returns (1..10).map { 53 }

            // Sleep RMSSD map has consistent 32f
            coEvery { hrvDao.getSleepRmssdForSessionsMap(listOf("today")) } returns mapOf("today" to listOf(32f))
            coEvery { hrvDao.getSleepRmssdForSession("today") } returns listOf(32f)

            val summarySlot1 = io.mockk.slot<DailySummaryEntity>()
            coEvery { dailySummaryDao.upsert(capture(summarySlot1)) } returns Unit
            repo.computeAndPersistDailySummary(today)
            val firstHrvBaseline = summarySlot1.captured.hrvBaseline

            val summarySlot2 = io.mockk.slot<DailySummaryEntity>()
            coEvery { dailySummaryDao.upsert(capture(summarySlot2)) } returns Unit
            repo.computeAndPersistDailySummary(today)
            val secondHrvBaseline = summarySlot2.captured.hrvBaseline

            kotlin.test.assertEquals(
                firstHrvBaseline,
                secondHrvBaseline,
                "HRV baseline must remain stable and identical",
            )
        }
}
