package app.readylytics.health.feature.dashboard.presentation

import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardCatalog
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator
import app.readylytics.health.feature.dashboard.usecase.LiveResidualFatigue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class DashboardTrendSeriesFactoryTest {
    private val factory = DashboardTrendSeriesFactory(TrainingStressBalanceCalculator())
    private val date = LocalDate.of(2026, 3, 10)

    private fun build(
        summaries: List<DailySummary>,
        preferences: UserPreferences = UserPreferences(),
        bodyTempBaseline: Float? = null,
        live: LiveResidualFatigue = LiveResidualFatigue.NotApplicable,
    ) = factory.build(date, summaries, preferences, bodyTempBaseline, live)

    @Test
    fun `series covers the seven days ending on the selected date with gaps as null`() {
        val trends =
            build(
                listOf(
                    DailySummary(date = date.minusDays(7), stepCount = 1),
                    DailySummary(date = date.minusDays(6), stepCount = 2),
                    DailySummary(date = date, stepCount = 3),
                    DailySummary(date = date.plusDays(1), stepCount = 4),
                ),
            )

        assertEquals(listOf(2f, null, null, null, null, null, 3f), trends.getValue(CardId.STEPS).values)
    }

    @Test
    fun `every dashboard trend card has a series and no other card does`() {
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
    fun `reference lines use the selected day's baseline and the goals`() {
        val trends =
            build(
                summaries =
                    listOf(
                        DailySummary(date = date, rhrBpm = 55.4f, baselineCalculatedAtDate = date),
                    ),
                preferences = UserPreferences(stepGoal = 9000, goalSleepHours = 7.5f),
                bodyTempBaseline = 36.5f,
            )

        assertEquals(55f, trends.getValue(CardId.RESTING_HR).reference)
        assertEquals(9000f, trends.getValue(CardId.STEPS).reference)
        assertEquals(450f, trends.getValue(CardId.SLEEP_DURATION).reference)
        assertEquals(36.5f, trends.getValue(CardId.BODY_TEMPERATURE).reference)
        assertNull(trends.getValue(CardId.WEIGHT).reference)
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
