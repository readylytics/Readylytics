package app.readylytics.health.core.database.data.local

import app.readylytics.health.core.databaseschema.data.local.dao.HealthMutationStateDao
import app.readylytics.health.core.databaseschema.data.local.entity.HealthMutationStateEntity
import app.readylytics.health.core.model.domain.repository.ScoringRepository
import app.readylytics.health.core.scoring.domain.recompute.RecomputeTodayUseCase
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks [RecomputeTodayUseCase] against the real coordinator. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecomputeTodayCoordinationTest {
    private val stateDao = mockk<HealthMutationStateDao>()
    private val coordinator = HealthMutationCoordinatorImpl(stateDao)
    private val scoring = mockk<ScoringRepository>(relaxed = true)
    private val day = LocalDate.of(2026, 9, 26)
    private val useCase = RecomputeTodayUseCase(coordinator, scoring)

    init {
        coEvery { stateDao.getOrCreate() } returns HealthMutationStateEntity()
    }

    @Test
    fun recomputeWaitsUntilEntireMultiDayRunFinishes() = runTest {
        val events = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val run = async {
            coordinator.withMutation {
                events += "day1"
                release.await()
                events += "day2"
            }
        }
        runCurrent()
        coEvery { scoring.computeAndPersistDailySummary(day) } coAnswers { events += "today" }
        val today = async { useCase.execute(day) }
        runCurrent()
        assertEquals(listOf("day1"), events)
        release.complete(Unit)
        run.await()
        assertTrue(today.await().isSuccess)
        assertEquals(listOf("day1", "day2", "today"), events)
    }
}
