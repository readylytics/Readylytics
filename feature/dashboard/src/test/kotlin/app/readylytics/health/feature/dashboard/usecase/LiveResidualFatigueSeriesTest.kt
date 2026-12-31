package app.readylytics.health.feature.dashboard.usecase

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailySeries
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class LiveResidualFatigueSeriesTest {
    private val histories =
        mapOf(
            CardId.RESIDUAL_FATIGUE to
                DailySeries(LocalDate.of(2026, 3, 10), values = listOf(30f, 40f), reference = listOf(null, null)),
        )

    private fun values(live: LiveResidualFatigue) =
        histories.endingOnLiveResidualFatigue(live).getValue(CardId.RESIDUAL_FATIGUE).values

    @Test
    fun `residual fatigue ends on the live value shown by the card`() {
        assertEquals(listOf(30f, 12f), values(LiveResidualFatigue.Value(12f)))
        assertEquals(listOf(30f, null), values(LiveResidualFatigue.Unavailable))
        assertEquals(listOf(30f, 40f), values(LiveResidualFatigue.NotApplicable))
    }
}
