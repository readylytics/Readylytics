package app.readylytics.health.core.database.domain.scoring.golden

import app.readylytics.health.core.database.testutil.nightHeartRateCalculatorsForTest
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.repository.BodyMetricsDataLoader
import app.readylytics.health.core.database.data.repository.ScoringDayDataLoader
import app.readylytics.health.core.database.data.repository.ScoringHeartRateDataLoader
import app.readylytics.health.core.database.data.repository.ScoringSeriesLoader
import app.readylytics.health.core.database.data.repository.SleepSessionRepositoryImpl
import app.readylytics.health.core.database.testutil.FIXED_TEST_CLOCK
import app.readylytics.health.core.database.testutil.RecommendationTestDeps
import app.readylytics.health.core.database.testutil.ScoringTestLoaders
import app.readylytics.health.core.database.testutil.ScoringTestUseCases
import app.readylytics.health.core.database.testutil.createScoringHistoryRepositoryForTest
import app.readylytics.health.core.database.testutil.createScoringRepositoryForTest
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.scoring.domain.dailysummary.ReadinessSummaryCoordinator
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringRepositoryImpl
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringRuntime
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
internal class GoldenScoringRepositoryFactory(
    private val db: HealthDatabase,
    /** Lets a test observe the scoring reads. */
    private val decorateHistory: (ScoringHistoryRepository) -> ScoringHistoryRepository = { it },
    /** Score the morning recommendation from real recovery inputs instead of relaxed mocks. */
    private val realRecommendation: Boolean = false,
) {
    fun create(settingsRepository: SettingsRepository): ScoringRepositoryImpl {
        val history =
            decorateHistory(
                createScoringHistoryRepositoryForTest(
                    db.heartRateDao(),
                    db.hrvDao(),
                    db.sleepSessionDao(),
                    db.dailySummaryDao(),
                    db.minuteBucketDao(),
                ),
            )
        val loadStrategy = LoadScoringStrategy()
        val calculator =
            CompositeScoringCalculator(
                sleepStrategy = SleepScoringStrategy(loadStrategy),
                rasStrategy = RasScoringStrategy(),
                loadStrategy = loadStrategy,
            )
        val baseline = BaselineComputer(history, calculator)
        val configFactory = ScoringConfigFactory()
        val sleepMetrics = createSleepMetrics(history, calculator, baseline, configFactory)
        val loaders = createLoaders()
        val resolveBaselines = ResolveDailyBaselinesUseCase(baseline)
        val readiness =
            ReadinessSummaryCoordinator(
                dataLoader = loaders.dataLoader,
                seriesLoader = loaders.seriesLoader,
                scoringHistoryRepository = history,
                baselineComputer = baseline,
                buildLoadSeriesUseCase = BuildLoadSeriesUseCase(calculator),
                computeSleepMetricsUseCase = sleepMetrics,
                resolveDailyBaselinesUseCase = resolveBaselines,
                assembleDailySummaryUseCase = AssembleDailySummaryUseCase(),
                nightHeartRates = nightHeartRateCalculatorsForTest(history),
            )
        return createScoringRepositoryForTest(
            loaders = loaders,
            useCases = ScoringTestUseCases(
                computeDailyTrimp = ComputeDailyTrimpUseCase(ComputeWorkoutTrimpUseCase()),
                resolveDailyBaselines = resolveBaselines,
                computeTrainingReadiness = ComputeTrainingReadinessUseCase(calculator),
            ),
            settingsRepo = settingsRepository,
            baselineComputer = baseline,
            scoringConfigFactory = configFactory,
            scoringHistoryRepository = history,
            readinessSummaryCoordinator = readiness,
            runtime = ScoringRuntime(UnconfinedTestDispatcher(), FIXED_TEST_CLOCK),
            recommendation = createRecommendationDeps(sleepMetrics, history),
        )
    }

    private fun createRecommendationDeps(
        sleepMetrics: ComputeSleepMetricsUseCase,
        history: ScoringHistoryRepository,
    ) = if (realRecommendation) {
        RecommendationTestDeps(
            sleepSessionRepository = SleepSessionRepositoryImpl(db.sleepSessionDao(), db.sleepStageDao()),
            computeSleepMetricsUseCase = sleepMetrics,
            hrvResolver = CurrentNightHrvResolver(history),
        )
    } else {
        RecommendationTestDeps()
    }

    private fun createLoaders() =
        ScoringTestLoaders(
            ScoringDayDataLoader(db.workoutDao(), db.sleepSessionDao(), db.dailySummaryDao()),
            BodyMetricsDataLoader(
                db.weightRecordDao(),
                db.bodyFatRecordDao(),
                db.bloodPressureRecordDao(),
                db.oxygenSaturationRecordDao(),
                db.bodyTemperatureRecordDao(),
                db.vo2MaxRecordDao(),
            ),
            ScoringSeriesLoader(db.workoutDao(), db.dailySummaryDao()),
            ScoringHeartRateDataLoader(db.heartRateDao(), db.minuteBucketDao()),
        )

    private fun createSleepMetrics(
        history: ScoringHistoryRepository,
        calculator: CompositeScoringCalculator,
        baseline: BaselineComputer,
        configFactory: ScoringConfigFactory,
    ): ComputeSleepMetricsUseCase {
        val sessions = SleepSessionRepositoryImpl(db.sleepSessionDao(), db.sleepStageDao())
        val circadian =
            CircadianConsistencyRepository(
                sessions,
                FakeSettingsRepository(UserPreferences()),
                FakeEncryptionManager(),
            )
        return ComputeSleepMetricsUseCase(
            collaborators =
                SleepMetricsCollaborators(
                    baselineComputer = baseline,
                    scoringHistoryRepository = history,
                    scoringCalculator = calculator,
                    scoringConfigFactory = configFactory,
                    encryptionManager = FakeEncryptionManager(),
                    hrvResolver = CurrentNightHrvResolver(history),
                    sleepingHrCalculator = SleepingHrCalculator(history),
                    nadirAnalyzer = SleepNadirAnalyzer(calculator),
                    coverageValidator = HrCoverageValidator(),
                    sleepModifierResolver = SleepModifierResolver(sessions, circadian),
                ),
        )
    }
}
