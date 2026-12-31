package app.readylytics.health.core.database.testutil

import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.scoring.domain.dailysummary.BaseSummaryAssembler
import app.readylytics.health.core.scoring.domain.dailysummary.CalibrationGate
import app.readylytics.health.core.scoring.domain.dailysummary.DailyTrimpComputer
import app.readylytics.health.core.scoring.domain.dailysummary.DayAssembler
import app.readylytics.health.core.scoring.domain.dailysummary.FinalSummaryAssembler
import app.readylytics.health.core.scoring.domain.dailysummary.LoadSeriesResolver
import app.readylytics.health.core.scoring.domain.dailysummary.RasTotalsComputer
import app.readylytics.health.core.scoring.domain.dailysummary.ReadinessSummaryCoordinator
import app.readylytics.health.core.scoring.domain.dailysummary.ResidualFatigueComputer
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringDayContextResolver
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringRepositoryImpl
import app.readylytics.health.core.scoring.domain.dailysummary.ScoringRuntime
import app.readylytics.health.core.scoring.domain.dailysummary.Vo2MaxScoringDependencies
import app.readylytics.health.core.scoring.domain.dailysummary.WalkForwardContextLoader
import app.readylytics.health.core.scoring.domain.dailysummary.recommendation.MorningRecommendationAssembler
import app.readylytics.health.core.scoring.domain.dailysummary.recommendation.MorningRecoveryLoader
import app.readylytics.health.core.scoring.domain.dailysummary.recommendation.WorkoutExampleLoader
import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.ScoringConfigFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/**
 * Single construction seam for [ScoringRepositoryImpl] in tests: a production constructor change
 * only needs to touch this body, not every test.
 *
 * Builds the same collaborator graph Hilt does, by hand. Like the Hilt `@Singleton` graph, one
 * [ResidualFatigueComputer] and one [CalibrationGate] are shared by every collaborator that needs
 * them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun createScoringRepositoryForTest(
    loaders: ScoringTestLoaders,
    useCases: ScoringTestUseCases,
    settingsRepo: SettingsRepository,
    baselineComputer: BaselineComputer,
    scoringConfigFactory: ScoringConfigFactory,
    scoringHistoryRepository: ScoringHistoryRepository,
    readinessSummaryCoordinator: ReadinessSummaryCoordinator,
    runtime: ScoringRuntime = ScoringRuntime(UnconfinedTestDispatcher(), FIXED_TEST_CLOCK),
    recommendation: RecommendationTestDeps = RecommendationTestDeps(),
): ScoringRepositoryImpl {
    val graph =
        ScoringTestGraph(
            loaders,
            useCases,
            baselineComputer,
            scoringConfigFactory,
            scoringHistoryRepository,
            readinessSummaryCoordinator,
            recommendation,
        )
    return ScoringRepositoryImpl(
        settingsRepo = settingsRepo,
        dayAssembler = graph.dayAssembler(runtime),
        dataLoader = loaders.dataLoader,
        residualFatigueComputer = graph.residualFatigueComputer,
        walkForwardContextLoader = graph.walkForwardContextLoader(),
        runtime = runtime,
    )
}

private class ScoringTestGraph(
    private val loaders: ScoringTestLoaders,
    private val useCases: ScoringTestUseCases,
    private val baselineComputer: BaselineComputer,
    private val scoringConfigFactory: ScoringConfigFactory,
    private val scoringHistoryRepository: ScoringHistoryRepository,
    private val readinessSummaryCoordinator: ReadinessSummaryCoordinator,
    private val recommendation: RecommendationTestDeps,
) {
    val residualFatigueComputer = ResidualFatigueComputer(loaders.dataLoader, useCases.computeResidualFatigue)
    private val calibrationGate = CalibrationGate(scoringHistoryRepository)

    fun walkForwardContextLoader(): WalkForwardContextLoader =
        WalkForwardContextLoader(
            loaders.seriesLoader,
            loaders.bodyMetricsDataLoader,
            baselineComputer,
            scoringHistoryRepository,
            residualFatigueComputer,
        )

    fun dayAssembler(runtime: ScoringRuntime): DayAssembler =
        DayAssembler(
            readinessSummaryCoordinator = readinessSummaryCoordinator,
            dataLoader = loaders.dataLoader,
            dailyTrimpComputer =
                DailyTrimpComputer(
                    loaders.dataLoader,
                    loaders.heartRateDataLoader,
                    useCases.computeDailyTrimp,
                    useCases.assembleEverydayLoadInput,
                ),
            rasTotalsComputer = RasTotalsComputer(loaders.seriesLoader),
            finalSummaryAssembler = finalSummaryAssembler(),
            morningRecommendationAssembler = morningRecommendationAssembler(),
            scoringDayContextResolver =
                ScoringDayContextResolver(
                    scoringConfigFactory,
                    useCases.resolveDailyBaselines,
                    scoringHistoryRepository,
                ),
            defaultDispatcher = runtime.defaultDispatcher,
        )

    private fun finalSummaryAssembler(): FinalSummaryAssembler =
        FinalSummaryAssembler(
            BaseSummaryAssembler(loaders.bodyMetricsDataLoader),
            calibrationGate,
            baselineComputer,
            loaders.bodyMetricsDataLoader,
            readinessSummaryCoordinator,
            residualFatigueComputer,
            useCases.computeTrainingReadiness,
            Vo2MaxScoringDependencies(
                useCases.uthVo2MaxCalculator,
                useCases.materkoAdaptedVo2MaxCalculator,
                useCases.vo2MaxSourceResolver,
            ),
        )

    private fun morningRecommendationAssembler(): MorningRecommendationAssembler =
        MorningRecommendationAssembler(
            recommendation.sleepSessionRepository,
            MorningRecoveryLoader(
                recommendation.sleepSessionRepository,
                recommendation.computeSleepMetricsUseCase,
                recommendation.hrvResolver,
                residualFatigueComputer,
                scoringConfigFactory,
                baselineComputer,
                calibrationGate,
                LoadSeriesResolver(loaders.seriesLoader, recommendation.buildLoadSeriesUseCase),
            ),
            WorkoutExampleLoader(
                recommendation.workoutRepository,
                recommendation.dailySummaryRepository,
                recommendation.getWorkoutDisplayMetricsUseCase,
            ),
        )
}
