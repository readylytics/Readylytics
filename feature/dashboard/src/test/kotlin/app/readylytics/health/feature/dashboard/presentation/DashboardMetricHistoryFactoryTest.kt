package app.readylytics.health.feature.dashboard.presentation

import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardCatalog
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator
import app.readylytics.health.core.ui.components.metriccard.HistoryScale
import app.readylytics.health.feature.dashboard.usecase.LiveResidualFatigue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class DashboardMetricHistoryFactoryTest {
    private val factory = DashboardMetricHistoryFactory(TrainingStressBalanceCalculator())
    private val date = LocalDate.of(2026, 3, 10)

    private fun build(
        summaries: List<DailySummary>,
        preferences: UserPreferences = UserPreferences(),
        bodyTempBaseline: Float? = null,
        live: LiveResidualFatigue = LiveResidualFatigue.NotApplicable,
    ) = factory.build(date, summaries, preferences, bodyTempBaseline, live)

    @Test
    fun `series covers the seven days ending on the selected date with gaps as null`() {
        val histories =
            build(
                listOf(
                    DailySummary(date = date.minusDays(7), stepCount = 1),
                    DailySummary(date = date.minusDays(6), stepCount = 2),
                    DailySummary(date = date, stepCount = 3),
                    DailySummary(date = date.plusDays(1), stepCount = 4),
                ),
            )

        assertEquals(listOf(2f, null, null, null, null, null, 3f), histories.getValue(CardId.STEPS).values)
    }

    @Test
    fun `every card offering a history mode has a series and no other card does`() {
        val offered =
            CardId.entries.filter {
                DashboardCardCatalog
                    .dashboardSpec(it)
                    ?.supportedModes
                    ?.contains(DashboardCardDisplayMode.TREND) == true
            }

        assertEquals(offered.toSet(), build(emptyList()).keys)
    }

    @Test
    fun `totals start at zero and measurements follow their data range`() {
        val histories = build(emptyList())

        assertEquals(HistoryScale.FROM_ZERO, histories.getValue(CardId.STEPS).scale)
        assertEquals(HistoryScale.FROM_ZERO, histories.getValue(CardId.TSB).scale)
        assertEquals(HistoryScale.DATA_RANGE, histories.getValue(CardId.WEIGHT).scale)
        assertEquals(date, histories.getValue(CardId.WEIGHT).endDate)
    }

    @Test
    fun `load values follow the selected load source`() {
        val summary = DailySummary(date = date, readinessWorkoutOnly = 60f, readinessEverydayHr = 75f)

        val everyday =
            build(
                listOf(summary),
                UserPreferences(strainLoadSourceMode = LoadSourceMode.EVERYDAY_HEART_RATE),
            )
        val workout =
            build(
                listOf(summary),
                UserPreferences(strainLoadSourceMode = LoadSourceMode.WORKOUT_ONLY),
            )

        assertEquals(75f, everyday.getValue(CardId.READINESS).values.last())
        assertEquals(60f, workout.getValue(CardId.READINESS).values.last())
    }

    @Test
    fun `goals and the body temperature baseline are the same for every day`() {
        val histories =
            build(
                summaries = listOf(DailySummary(date = date.minusDays(1)), DailySummary(date = date)),
                preferences = UserPreferences(stepGoal = 9000, goalSleepHours = 7.5f),
                bodyTempBaseline = 36.5f,
            )

        fun reference(cardId: CardId) = histories.getValue(cardId).reference.filterNotNull()

        assertEquals(listOf(9000f, 9000f), reference(CardId.STEPS))
        assertEquals(listOf(450f, 450f), reference(CardId.SLEEP_DURATION))
        assertEquals(listOf(36.5f, 36.5f), reference(CardId.BODY_TEMPERATURE))
        assertEquals(emptyList<Float>(), reference(CardId.WEIGHT))
    }

    @Test
    fun `personal baselines move with the day they were stored for`() {
        fun day(
            daysBack: Long,
            baseline: Float,
        ) = date.minusDays(daysBack).let {
            DailySummary(
                date = it,
                rhrBpm = baseline,
                sleepingHrBaselineBpm = baseline - 2f,
                hrvBaseline = baseline.toInt() - 10,
                baselineCalculatedAtDate = it,
            )
        }

        val histories = build(listOf(day(2, 57f), day(0, 55f)))

        fun reference(cardId: CardId) = histories.getValue(cardId).reference.takeLast(3)

        assertEquals(listOf(57f, null, 55f), reference(CardId.RESTING_HR))
        assertEquals(listOf(55f, null, 53f), reference(CardId.SLEEP_RHR))
        assertEquals(listOf(47f, null, 45f), reference(CardId.HRV))
    }

    @Test
    fun `residual fatigue ends on the live value shown by the card`() {
        val summaries = listOf(DailySummary(date = date, residualFatigue = 40f))

        fun lastValue(live: LiveResidualFatigue) =
            build(summaries, live = live).getValue(CardId.RESIDUAL_FATIGUE).values.last()

        assertEquals(12f, lastValue(LiveResidualFatigue.Value(12f)))
        assertNull(lastValue(LiveResidualFatigue.Unavailable))
        assertEquals(40f, lastValue(LiveResidualFatigue.NotApplicable))
    }
}
