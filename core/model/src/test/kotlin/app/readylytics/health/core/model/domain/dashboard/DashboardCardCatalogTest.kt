package app.readylytics.health.core.model.domain.dashboard

import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardCardCatalogTest {
    private val expectedDefaults =
        mapOf(
            CardId.SLEEP_SCORE to DashboardCardDisplayMode.GAUGE,
            CardId.READINESS to DashboardCardDisplayMode.GAUGE,
            CardId.STEPS to DashboardCardDisplayMode.BAR,
            CardId.HRV to DashboardCardDisplayMode.VALUE,
            CardId.SLEEP_RHR to DashboardCardDisplayMode.VALUE,
            CardId.SLEEP_DURATION to DashboardCardDisplayMode.VALUE,
            CardId.STRAIN_RATIO to DashboardCardDisplayMode.VALUE,
            CardId.RAS_DAILY to DashboardCardDisplayMode.VALUE,
            CardId.CIRCADIAN_CONSISTENCY to DashboardCardDisplayMode.VALUE,
            CardId.RESTING_HR to DashboardCardDisplayMode.VALUE,
            CardId.SLEEP_EFFICIENCY to DashboardCardDisplayMode.VALUE,
            CardId.HEART_RATE to DashboardCardDisplayMode.VALUE,
            CardId.WEIGHT to DashboardCardDisplayMode.VALUE,
            CardId.BODY_FAT to DashboardCardDisplayMode.VALUE,
            CardId.BLOOD_PRESSURE to DashboardCardDisplayMode.VALUE,
            CardId.OXYGEN_SATURATION to DashboardCardDisplayMode.VALUE,
            CardId.BODY_TEMPERATURE to DashboardCardDisplayMode.VALUE,
            CardId.RESIDUAL_FATIGUE to DashboardCardDisplayMode.GAUGE,
            CardId.TRAINING_READINESS to DashboardCardDisplayMode.GAUGE,
        )

    @Test
    fun `catalog has correct legacy defaults and supported modes`() {
        expectedDefaults.forEach { (cardId, defaultMode) ->
            val spec = DashboardCardCatalog.spec(cardId)
            assertNotNull("Missing spec for $cardId", spec)
            assertEquals(defaultMode, spec!!.legacyDefaultMode)

            when (cardId) {
                CardId.HEART_RATE, CardId.BLOOD_PRESSURE -> {
                    assertEquals(listOf(DashboardCardDisplayMode.VALUE), spec.supportedModes)
                }
                CardId.STEPS -> {
                    assertEquals(listOf(DashboardCardDisplayMode.BAR), spec.supportedModes)
                }
                else -> {
                    assertEquals(
                        listOf(
                            DashboardCardDisplayMode.GAUGE,
                            DashboardCardDisplayMode.BAR,
                            DashboardCardDisplayMode.VALUE,
                        ),
                        spec.supportedModes,
                    )
                }
            }
        }
    }

    @Test
    fun `history modes are offered on the dashboard only`() {
        val config = CardConfiguration(CardId.HRV, requestedDisplayMode = DashboardCardDisplayMode.TREND)

        assertEquals(DashboardCardDisplayMode.TREND, DashboardCardCatalog.dashboardRequestedMode(config))
        assertEquals(DashboardCardDisplayMode.VALUE, DashboardCardCatalog.requestedMode(config))
        assertEquals(DashboardCardDisplayMode.VALUE, DashboardCardCatalog.workoutsRequestedMode(config))
    }

    @Test
    fun `dashboard steps switches between bar, trend and daily bars`() {
        assertEquals(
            listOf(DashboardCardDisplayMode.BAR, DashboardCardDisplayMode.TREND, DashboardCardDisplayMode.DAILY_BARS),
            DashboardCardCatalog.dashboardSpec(CardId.STEPS)?.supportedModes,
        )
    }

    @Test
    fun `cards without stored daily history offer no trend`() {
        listOf(
            CardId.SLEEP_EFFICIENCY,
            CardId.CIRCADIAN_CONSISTENCY,
            CardId.HEART_RATE,
            CardId.BLOOD_PRESSURE,
        ).forEach { cardId ->
            val modes = DashboardCardCatalog.dashboardSpec(cardId)!!.supportedModes
            assertFalse(DashboardCardDisplayMode.TREND in modes)
            assertFalse(DashboardCardDisplayMode.DAILY_BARS in modes)
        }
    }

    @Test
    fun `unsupported request safely renders legacy default`() {
        val config =
            CardConfiguration(
                cardId = CardId.HEART_RATE,
                requestedDisplayMode = DashboardCardDisplayMode.GAUGE, // Not supported by HEART_RATE
            )

        assertEquals(DashboardCardDisplayMode.VALUE, DashboardCardCatalog.requestedMode(config))
    }

    @Test
    fun `Insights, AI recommendation, and workout recommendation are not in catalog`() {
        assertNull(DashboardCardCatalog.spec(CardId.INSIGHTS))
        assertNull(DashboardCardCatalog.spec(CardId.AI_RECOMMENDATION))
        assertNull(DashboardCardCatalog.spec(CardId.WORKOUT_RECOMMENDATION))
    }

    @Test
    fun `every default dashboard card except the bespoke cards has a catalog spec`() {
        val bespokeCards = setOf(CardId.INSIGHTS, CardId.AI_RECOMMENDATION, CardId.WORKOUT_RECOMMENDATION)
        SettingsDefaults.DEFAULT_DASHBOARD_CARDS
            .map { it.cardId }
            .filter { it !in bespokeCards }
            .forEach { cardId ->
                assertNotNull("Missing catalog spec for $cardId", DashboardCardCatalog.spec(cardId))
            }
    }

    @Test
    fun `AI recommendation card is a visible default`() {
        val aiCard = SettingsDefaults.DEFAULT_DASHBOARD_CARDS.first { it.cardId == CardId.AI_RECOMMENDATION }

        assertEquals(CardId.AI_RECOMMENDATION, aiCard.cardId)
        assertTrue(aiCard.isVisible)
        assertEquals(1, SettingsDefaults.DEFAULT_DASHBOARD_CARDS.count { it.cardId == CardId.AI_RECOMMENDATION })
    }

    @Test
    fun `applyGlobalDisplayMode overrides cards that support the requested mode`() {
        val configs =
            listOf(
                CardConfiguration(cardId = CardId.SLEEP_SCORE, requestedDisplayMode = null),
                CardConfiguration(cardId = CardId.HRV, requestedDisplayMode = DashboardCardDisplayMode.BAR),
            )

        val result = DashboardCardCatalog.applyGlobalDisplayMode(configs, DashboardCardDisplayMode.GAUGE)

        assertEquals(
            DashboardCardDisplayMode.GAUGE,
            result.first { it.cardId == CardId.SLEEP_SCORE }.requestedDisplayMode,
        )
        assertEquals(
            DashboardCardDisplayMode.GAUGE,
            result.first { it.cardId == CardId.HRV }.requestedDisplayMode,
        )
    }

    @Test
    fun `applyGlobalDisplayMode leaves cards unchanged when the mode is unsupported`() {
        val configs =
            listOf(
                CardConfiguration(cardId = CardId.HEART_RATE, requestedDisplayMode = null),
                CardConfiguration(cardId = CardId.STEPS, requestedDisplayMode = null),
            )

        val result = DashboardCardCatalog.applyGlobalDisplayMode(configs, DashboardCardDisplayMode.GAUGE)

        assertNull(result.first { it.cardId == CardId.HEART_RATE }.requestedDisplayMode)
        assertNull(result.first { it.cardId == CardId.STEPS }.requestedDisplayMode)
    }

    @Test
    fun `applyGlobalDisplayMode leaves cards with no catalog spec unchanged`() {
        val configs = listOf(CardConfiguration(cardId = CardId.INSIGHTS, requestedDisplayMode = null))

        val result = DashboardCardCatalog.applyGlobalDisplayMode(configs, DashboardCardDisplayMode.VALUE)

        assertNull(result.first { it.cardId == CardId.INSIGHTS }.requestedDisplayMode)
    }

    @Test
    fun `resetAllDisplayModes clears every card's requestedDisplayMode`() {
        val configs =
            listOf(
                CardConfiguration(cardId = CardId.SLEEP_SCORE, requestedDisplayMode = DashboardCardDisplayMode.GAUGE),
                CardConfiguration(cardId = CardId.HRV, requestedDisplayMode = DashboardCardDisplayMode.BAR),
                CardConfiguration(cardId = CardId.INSIGHTS, requestedDisplayMode = null),
            )

        val result = DashboardCardCatalog.resetAllDisplayModes(configs)

        result.forEach { assertNull(it.requestedDisplayMode) }
    }

    @Test
    fun `resetAllDisplayModes preserves card identity, visibility, and position`() {
        val configs =
            listOf(
                CardConfiguration(
                    cardId = CardId.STEPS,
                    isVisible = false,
                    position = 3,
                    requestedDisplayMode = DashboardCardDisplayMode.BAR,
                ),
            )

        val result = DashboardCardCatalog.resetAllDisplayModes(configs)

        assertEquals(CardId.STEPS, result.single().cardId)
        assertFalse(result.single().isVisible)
        assertEquals(3, result.single().position)
    }

    @Test
    fun `DashboardCardCatalog registers RESIDUAL_FATIGUE spec with all display modes`() {
        val spec = DashboardCardCatalog.spec(CardId.RESIDUAL_FATIGUE)
        assertNotNull(spec)
        assertEquals(DashboardCardDisplayMode.GAUGE, spec?.legacyDefaultMode)
        assertEquals(
            listOf(DashboardCardDisplayMode.GAUGE, DashboardCardDisplayMode.BAR, DashboardCardDisplayMode.VALUE),
            spec?.supportedModes,
        )
    }

    @Test
    fun `training readiness dashboard card is default hidden and supports readiness display modes`() {
        val allModes =
            listOf(DashboardCardDisplayMode.GAUGE, DashboardCardDisplayMode.BAR, DashboardCardDisplayMode.VALUE)

        assertEquals(
            ModeSpec(DashboardCardDisplayMode.GAUGE, allModes),
            DashboardCardCatalog.spec(CardId.TRAINING_READINESS),
        )
        assertFalse(
            SettingsDefaults.DEFAULT_DASHBOARD_CARDS.single { it.cardId == CardId.TRAINING_READINESS }.isVisible,
        )
    }

    @Test
    fun `workout recommendation card is a visible default appended after every existing card`() {
        val card = SettingsDefaults.DEFAULT_DASHBOARD_CARDS.single { it.cardId == CardId.WORKOUT_RECOMMENDATION }

        assertTrue(card.isVisible)
        assertEquals(23, card.position)
        assertTrue(
            SettingsDefaults.DEFAULT_DASHBOARD_CARDS
                .filter { it.cardId != CardId.WORKOUT_RECOMMENDATION }
                .all { it.position < card.position },
        )
    }

    @Test
    fun `workouts RAS card is pinned to VALUE while dashboard RAS keeps every mode`() {
        assertEquals(
            listOf(DashboardCardDisplayMode.VALUE),
            DashboardCardCatalog.workoutsSpec(CardId.RAS_DAILY)?.supportedModes,
        )
        assertEquals(3, DashboardCardCatalog.spec(CardId.RAS_DAILY)?.supportedModes?.size)
        assertEquals(
            DashboardCardCatalog.spec(CardId.STRAIN_RATIO),
            DashboardCardCatalog.workoutsSpec(CardId.STRAIN_RATIO),
        )
        val persistedGauge = CardConfiguration(CardId.RAS_DAILY, requestedDisplayMode = DashboardCardDisplayMode.GAUGE)
        assertEquals(DashboardCardDisplayMode.VALUE, DashboardCardCatalog.workoutsRequestedMode(persistedGauge))
    }

    @Test
    fun `global mode with workouts spec skips RAS but updates other workout cards`() {
        val configs =
            listOf(
                CardConfiguration(CardId.RAS_DAILY, requestedDisplayMode = null),
                CardConfiguration(CardId.STRAIN_RATIO, requestedDisplayMode = null),
            )

        val updated =
            DashboardCardCatalog.applyGlobalDisplayMode(
                configs,
                DashboardCardDisplayMode.BAR,
                DashboardCardCatalog::workoutsSpec,
            )

        assertNull(updated.first { it.cardId == CardId.RAS_DAILY }.requestedDisplayMode)
        assertEquals(
            DashboardCardDisplayMode.BAR,
            updated.first { it.cardId == CardId.STRAIN_RATIO }.requestedDisplayMode,
        )
    }

    @Test
    fun `workouts manage sheet offers no mode choice for RAS but keeps it for other cards`() {
        assertTrue(DashboardCardCatalog.workoutsSelectableModes(CardId.RAS_DAILY).isEmpty())
        assertEquals(
            DashboardCardCatalog.spec(CardId.STRAIN_RATIO)?.supportedModes,
            DashboardCardCatalog.workoutsSelectableModes(CardId.STRAIN_RATIO),
        )
    }
}
