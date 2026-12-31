package app.readylytics.health.core.database.testutil

import app.readylytics.health.core.model.domain.repository.DailySummaryRepository
import app.readylytics.health.core.model.domain.repository.SleepSessionRepository
import app.readylytics.health.core.model.domain.repository.WorkoutRepository
import app.readylytics.health.core.scoring.domain.scoring.BuildLoadSeriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.CompositeScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.ComputeSleepMetricsUseCase
import app.readylytics.health.core.scoring.domain.scoring.GetWorkoutDisplayMetricsUseCase
import app.readylytics.health.core.scoring.domain.scoring.sleep.CurrentNightHrvResolver
import app.readylytics.health.core.scoring.domain.scoring.strategies.LoadScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.RasScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.SleepScoringStrategy
import io.mockk.mockk

/**
 * Collaborators of the morning-recommendation wiring; relaxed mocks unless a test supplies real ones.
 * The load-series math is stateless, so it is always real.
 */
internal data class RecommendationTestDeps(
    val sleepSessionRepository: SleepSessionRepository = mockk(relaxed = true),
    val computeSleepMetricsUseCase: ComputeSleepMetricsUseCase = mockk(relaxed = true),
    val hrvResolver: CurrentNightHrvResolver = mockk(relaxed = true),
    val workoutRepository: WorkoutRepository = mockk(relaxed = true),
    val dailySummaryRepository: DailySummaryRepository = mockk(relaxed = true),
    val getWorkoutDisplayMetricsUseCase: GetWorkoutDisplayMetricsUseCase = mockk(relaxed = true),
    val buildLoadSeriesUseCase: BuildLoadSeriesUseCase = BuildLoadSeriesUseCase(realScoringCalculator()),
)

private fun realScoringCalculator(): CompositeScoringCalculator {
    val loadStrategy = LoadScoringStrategy()
    return CompositeScoringCalculator(
        sleepStrategy = SleepScoringStrategy(loadStrategy),
        rasStrategy = RasScoringStrategy(),
        loadStrategy = loadStrategy,
    )
}
