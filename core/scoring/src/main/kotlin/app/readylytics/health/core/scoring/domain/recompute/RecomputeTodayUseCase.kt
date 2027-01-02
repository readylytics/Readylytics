package app.readylytics.health.core.scoring.domain.recompute

import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.model.domain.scoring.RecomputeToday
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.domain.util.logE
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RecomputeTodayUseCase @Inject constructor(
    private val coordinator: HealthMutationCoordinator,
    private val scoringRepository: ScoringRepository,
) : RecomputeToday {

    override suspend fun execute(day: LocalDate): Result<Unit> {
        return try {
            coordinator.withMutation {
                scoringRepository.computeAndPersistDailySummary(day)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logE("RecomputeTodayUseCase", e) { "Failed to recompute day $day" }
            Result.failure(
                reason = e.message ?: "Failed to recompute day",
                code = "RECOMPUTE_TODAY_ERROR",
            )
        }
    }
}
