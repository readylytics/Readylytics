package app.readylytics.health.core.ui.components

import app.readylytics.health.core.model.domain.model.MetricStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class MetricStatusContainerToneTest {
    @Test
    fun neutralStatusSharesTheDefaultCardContainerTone() {
        assertEquals(MetricContainerTone.DEFAULT_CARD, MetricStatus.NEUTRAL.containerTone())
    }

    @Test
    fun noDataStatusKeepsDefaultCardContainerTone() {
        assertEquals(MetricContainerTone.DEFAULT_CARD, MetricStatus.NO_DATA.containerTone())
    }
}
