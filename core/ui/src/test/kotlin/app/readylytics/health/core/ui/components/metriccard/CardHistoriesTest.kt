package app.readylytics.health.core.ui.components.metriccard

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardCatalog
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.model.DailySeries
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class CardHistoriesTest {
    private val series = DailySeries(LocalDate.of(2026, 3, 10), values = listOf(1f, 2f), reference = listOf(3f, null))

    @Test
    fun `every card offering a history mode can be charted`() {
        val offered =
            CardId.entries.filter {
                DashboardCardCatalog.spec(it)?.supportedModes?.contains(DashboardCardDisplayMode.TREND) == true
            }

        assertEquals(offered.toSet(), offered.associateWith { series }.toCardHistories().keys)
    }

    @Test
    fun `totals start at zero and measurements follow their data range`() {
        val histories = listOf(CardId.STEPS, CardId.TSB, CardId.WEIGHT).associateWith { series }.toCardHistories()

        assertEquals(HistoryScale.FROM_ZERO, histories.getValue(CardId.STEPS).scale)
        assertEquals(HistoryScale.FROM_ZERO, histories.getValue(CardId.TSB).scale)
        assertEquals(HistoryScale.DATA_RANGE, histories.getValue(CardId.WEIGHT).scale)
    }

    @Test
    fun `scores and RAS have a fixed full scale`() {
        val expected =
            mapOf(
                CardId.SLEEP_SCORE to 100f,
                CardId.READINESS to 100f,
                CardId.TRAINING_READINESS to 100f,
                CardId.RAS_DAILY to 125f,
                CardId.STEPS to 0f,
            )

        val histories = expected.keys.associateWith { series }.toCardHistories()

        assertEquals(expected, histories.mapValues { it.value.fullScale })
    }

    @Test
    fun `the series is carried over unchanged`() {
        val history = mapOf(CardId.HRV to series).toCardHistories().getValue(CardId.HRV)

        assertEquals(series.values, history.values)
        assertEquals(series.reference, history.reference)
        assertEquals(series.endDate, history.endDate)
    }
}
