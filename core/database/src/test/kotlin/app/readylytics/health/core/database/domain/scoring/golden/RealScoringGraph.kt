package app.readylytics.health.core.database.domain.scoring.golden

import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.heartrate.ZoneThresholds
import app.readylytics.health.core.database.data.local.AuthoritativeHeartRateReader
import app.readylytics.health.core.database.data.local.RoomTransactionRunner
import app.readylytics.health.core.database.data.local.SessionLinkReconcilerImpl
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.repository.BodyMetricsDataLoader
import app.readylytics.health.core.database.data.repository.ScoringDayDataLoader
import app.readylytics.health.core.database.data.repository.ScoringHeartRateDataLoader
import app.readylytics.health.core.database.data.repository.ScoringSeriesLoader
import app.readylytics.health.core.database.data.repository.SleepSessionRepositoryImpl
import app.readylytics.health.core.database.testutil.ScoringTestLoaders
import app.readylytics.health.core.database.testutil.ScoringTestUseCases
import app.readylytics.health.core.database.testutil.createScoringHistoryRepositoryForTest
import app.readylytics.health.core.database.testutil.createScoringRepositoryForTest
import app.readylytics.health.core.database.testutil.nightHeartRateCalculatorsForTest
import app.readylytics.health.core.scoring.domain.dailysummary.ReadinessSummaryCoordinator
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringRepositoryImpl
import app.readylytics.health.core.scoring.domain.scoring.AssembleDailySummaryUseCase
import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.BuildLoadSeriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyRepository
import app.readylytics.health.core.scoring.domain.scoring.CompositeScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.ComputeDailyTrimpUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeSleepMetricsUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeTrainingReadinessUseCase
import app.readylytics.health.core.scoring.domain.scoring.ComputeWorkoutTrimpUseCase
import app.readylytics.health.core.scoring.domain.scoring.ResolveDailyBaselinesUseCase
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
import app.readylytics.health.core.testing.FakeEncryptionManager
import app.readylytics.health.core.testing.FakeSettingsRepository
import java.time.LocalDate
import java.time.ZoneId

/** The production scoring graph over the real Room [db]; only settings and encryption are fakes. */
internal fun createRealScoringRepository(
    db: HealthDatabase,
    settingsRepo: FakeSettingsRepository,
): ScoringRepositoryImpl {
    val scoringHistoryRepository =
        createScoringHistoryRepositoryForTest(
            db.heartRateDao(),
            db.hrvDao(),
            db.sleepSessionDao(),
            db.dailySummaryDao(),
            db.minuteBucketDao(),
        )
    val scoringCalculator = realScoringCalculator()
    val baselineComputer = BaselineComputer(scoringHistoryRepository, scoringCalculator)
    val scoringConfigFactory = ScoringConfigFactory()
    val dataLoader =
        ScoringDayDataLoader(db.workoutDao(), db.sleepSessionDao(), db.dailySummaryDao())
    val bodyMetricsDataLoader =
        BodyMetricsDataLoader(
            db.weightRecordDao(), db.bodyFatRecordDao(), db.bloodPressureRecordDao(),
            db.oxygenSaturationRecordDao(), db.bodyTemperatureRecordDao(),
            db.vo2MaxRecordDao(),
        )
    val seriesLoader = ScoringSeriesLoader(db.workoutDao(), db.dailySummaryDao())
    val heartRateDataLoader = ScoringHeartRateDataLoader(db.heartRateDao(), db.minuteBucketDao())
    val computeSleepMetricsUseCase =
        realSleepMetrics(db, settingsRepo, scoringHistoryRepository, scoringCalculator, scoringConfigFactory)
    val resolveDailyBaselinesUseCase = ResolveDailyBaselinesUseCase(baselineComputer)
    val readinessSummaryCoordinator =
        ReadinessSummaryCoordinator(
            dataLoader = dataLoader,
            seriesLoader = seriesLoader,
            scoringHistoryRepository = scoringHistoryRepository,
            baselineComputer = baselineComputer,
            buildLoadSeriesUseCase = BuildLoadSeriesUseCase(scoringCalculator),
            computeSleepMetricsUseCase = computeSleepMetricsUseCase,
            resolveDailyBaselinesUseCase = resolveDailyBaselinesUseCase,
            assembleDailySummaryUseCase = AssembleDailySummaryUseCase(),
            nightHeartRates = nightHeartRateCalculatorsForTest(scoringHistoryRepository),
        )

    return createScoringRepositoryForTest(
        loaders = ScoringTestLoaders(
            dataLoader = dataLoader,
            bodyMetricsDataLoader = bodyMetricsDataLoader,
            seriesLoader = seriesLoader,
            heartRateDataLoader = heartRateDataLoader,
        ),
        useCases = ScoringTestUseCases(
            computeDailyTrimp = ComputeDailyTrimpUseCase(ComputeWorkoutTrimpUseCase()),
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

private fun realScoringCalculator(): CompositeScoringCalculator {
    val loadScoringStrategy = LoadScoringStrategy()
    return CompositeScoringCalculator(
        sleepStrategy = SleepScoringStrategy(loadScoringStrategy),
        rasStrategy = RasScoringStrategy(),
        loadStrategy = loadScoringStrategy,
    )
}

private fun realSleepMetrics(
    db: HealthDatabase,
    settingsRepo: FakeSettingsRepository,
    scoringHistoryRepository: ScoringHistoryRepository,
    scoringCalculator: CompositeScoringCalculator,
    scoringConfigFactory: ScoringConfigFactory,
): ComputeSleepMetricsUseCase {
    val sleepSessionRepository = SleepSessionRepositoryImpl(db.sleepSessionDao(), db.sleepStageDao())
    val circadianConsistencyRepository =
        CircadianConsistencyRepository(sleepSessionRepository, settingsRepo, FakeEncryptionManager())
    return ComputeSleepMetricsUseCase(
        collaborators =
            SleepMetricsCollaborators(
                baselineComputer = BaselineComputer(scoringHistoryRepository, scoringCalculator),
                scoringHistoryRepository = scoringHistoryRepository,
                scoringCalculator = scoringCalculator,
                scoringConfigFactory = scoringConfigFactory,
                encryptionManager = FakeEncryptionManager(),
                hrvResolver = CurrentNightHrvResolver(scoringHistoryRepository),
                sleepingHrCalculator = SleepingHrCalculator(scoringHistoryRepository),
                nadirAnalyzer = SleepNadirAnalyzer(scoringCalculator),
                coverageValidator = HrCoverageValidator(),
                sleepModifierResolver = SleepModifierResolver(sleepSessionRepository, circadianConsistencyRepository),
            ),
    )
}

/** Tags the seeded samples with their sessions, as a historical resync does before it recomputes. */
internal suspend fun reconcileSessionLinks(
    db: HealthDatabase,
    prefs: UserPreferences,
    dates: ClosedRange<LocalDate>,
    zoneId: ZoneId,
) {
    SessionLinkReconcilerImpl(
        sleepSessionDao = db.sleepSessionDao(),
        workoutDao = db.workoutDao(),
        heartRateDao = db.heartRateDao(),
        hrvDao = db.hrvDao(),
        transactionRunner = RoomTransactionRunner(db),
        authoritativeReader = AuthoritativeHeartRateReader(db.heartRateDao(), db.minuteBucketDao()),
    ).reconcile(
        dates.start.minusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
        dates.endInclusive.plusDays(2).atStartOfDay(zoneId).toInstant().toEpochMilli(),
        ZoneThresholds.create(
            prefs.zone1MinBpm,
            prefs.zone1MaxBpm,
            prefs.zone2MaxBpm,
            prefs.zone3MaxBpm,
            prefs.zone4MaxBpm,
        ),
    )
}
