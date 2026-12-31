package app.readylytics.health.core.scoring.domain.dailysummary

import app.readylytics.health.core.model.domain.model.TimestampedTrimp
import app.readylytics.health.core.model.domain.repository.ScoringSeriesSource
import app.readylytics.health.core.model.domain.repository.WalkForwardTrimpContext
import app.readylytics.health.core.scoring.domain.scoring.BuildLoadSeriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.CompositeScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.strategies.LoadScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.RasScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.SleepScoringStrategy
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.TreeMap
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LoadSeriesResolverTest {
    private val zone = ZoneId.of("UTC")
    private val date = LocalDate.of(2026, 9, 5)
    private val source = mockk<ScoringSeriesSource>()
    private val loadStrategy = LoadScoringStrategy()
    private val resolver =
        LoadSeriesResolver(
            source,
            BuildLoadSeriesUseCase(
                CompositeScoringCalculator(SleepScoringStrategy(loadStrategy), RasScoringStrategy(), loadStrategy),
            ),
        )

    /** Steady history, with a large workout already stored on the target day itself. */
    private val workoutTrimp = history(steady = 60f)
    private val everydayTrimp = history(steady = 90f)

    private fun history(steady: Float): Map<LocalDate, Float> =
        (1L..60L).associate { date.minusDays(it) to steady } + (date to 900f)

    private fun points(series: Map<LocalDate, Float>): List<TimestampedTrimp> =
        series.map { (day, trimp) ->
            TimestampedTrimp(day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), trimp)
        }

    private fun request(
        trimp: Float,
        context: WalkForwardTrimpContext? = null,
    ) = LoadSeriesRequest(
        targetDate = date,
        zoneId = zone,
        nextDayMidnightMs = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        dailyTrimp = trimp,
        everydayTrimp = trimp,
        trimpContext = context,
    )

    private fun stubSource() {
        coEvery { source.loadWorkoutTrimpPoints(any(), any()) } returns points(workoutTrimp)
        coEvery { source.loadEverydayTrimpPoints(any(), any()) } returns points(everydayTrimp)
        coEvery { source.loadTrackingStartDate(any(), any()) } returns date.minusDays(60)
    }

    private fun walkForwardContext() =
        WalkForwardTrimpContext(TreeMap(workoutTrimp), TreeMap(everydayTrimp), date.minusDays(60))

    @Test
    fun `single-day and walk-forward paths agree`() =
        runTest {
            stubSource()

            val singleDay = resolver.resolve(request(trimp = 0f))
            val walkForward = resolver.resolve(request(trimp = 0f, context = walkForwardContext()))

            assertEquals(singleDay, walkForward)
        }

    @Test
    fun `the supplied trimp replaces what is stored for the target day`() =
        runTest {
            stubSource()

            val beforeTraining = resolver.resolve(request(trimp = 0f))
            val afterTraining = resolver.resolve(request(trimp = 900f))

            assertEquals(100f, beforeTraining.loadScore)
            assertTrue(afterTraining.loadScore < beforeTraining.loadScore)
        }

    @Test
    fun `resolving never writes into the shared walk-forward context`() =
        runTest {
            val context = walkForwardContext()

            resolver.resolve(request(trimp = 0f, context = context))

            assertEquals(900f, context.dailyTrimpByDate[date])
            assertEquals(900f, context.everydayTrimpByDate[date])
        }
}
