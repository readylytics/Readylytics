package app.readylytics.health.data.preferences

import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LegacyCardConfigurationSerializerTest {
    @Test
    fun serialize_validConfigurations_returnsJsonString() {
        val configs =
            listOf(
                CardConfiguration(CardId.SLEEP_SCORE, isVisible = true, position = 0),
                CardConfiguration(CardId.READINESS, isVisible = false, position = 1),
            )

        val json = LegacyCardConfigurationSerializer.serialize(configs)

        assertTrue(json.isNotEmpty())
        assertTrue(json.contains("SLEEP_SCORE"))
        assertTrue(json.contains("READINESS"))
    }

    @Test
    fun serialize_emptyList_returnsEmptyJson() {
        val json = LegacyCardConfigurationSerializer.serialize(emptyList())
        assertEquals("[]", json)
    }

    @Test
    fun deserialize_validJson_returnsCardConfigurations() {
        val json =
            """
                |[{"cardId":"SLEEP_SCORE","isVisible":true,"position":0},
                |{"cardId":"READINESS","isVisible":false,"position":1}]
            """.trimMargin()

        val result = LegacyCardConfigurationSerializer.deserialize(json)

        assertEquals(2, result.size)
        assertEquals(CardId.SLEEP_SCORE, result[0].cardId)
        assertTrue(result[0].isVisible)
        assertEquals(0, result[0].position)
        assertEquals(CardId.READINESS, result[1].cardId)
        assertEquals(false, result[1].isVisible)
        assertEquals(1, result[1].position)
    }

    @Test
    fun deserialize_emptyString_returnsEmptyList() {
        val result = LegacyCardConfigurationSerializer.deserialize("")
        assertEquals(emptyList(), result)
    }

    @Test
    fun deserialize_invalidJson_returnsEmptyList() {
        val result = LegacyCardConfigurationSerializer.deserialize("{invalid json")
        assertEquals(emptyList(), result)
    }

    @Test
    fun deserialize_withUnknownFields_ignoresAndParses() {
        val json = """[{"cardId":"SLEEP_SCORE","isVisible":true,"position":0,"unknownField":"value"}]"""

        val result = LegacyCardConfigurationSerializer.deserialize(json)

        assertEquals(1, result.size)
        assertEquals(CardId.SLEEP_SCORE, result[0].cardId)
    }

    @Test
    fun `deserialize_unknownRequestedDisplayMode_decodesToNullWithoutRejecting`() {
        val json = """[{"cardId":"HRV","isVisible":true,"position":0,"requestedDisplayMode":"HOLOGRAM"}]"""

        val result = LegacyCardConfigurationSerializer.deserialize(json)

        assertEquals(1, result.size)
        assertEquals(CardId.HRV, result[0].cardId)
        assertEquals(null, result[0].requestedDisplayMode)
    }

    @Test
    fun `deserialize_missingRequestedDisplayMode_decodesToNull`() {
        val json = """[{"cardId":"HRV","isVisible":true,"position":0}]"""

        val result = LegacyCardConfigurationSerializer.deserialize(json)

        assertEquals(1, result.size)
        assertEquals(null, result[0].requestedDisplayMode)
    }

    @Test
    fun roundTrip_serializeAndDeserialize_preservesRequestedDisplayMode() {
        val original =
            listOf(
                CardConfiguration(CardId.SLEEP_SCORE, requestedDisplayMode = DashboardCardDisplayMode.GAUGE),
                CardConfiguration(CardId.HRV, requestedDisplayMode = null),
            )

        val json = LegacyCardConfigurationSerializer.serialize(original)
        val deserialized = LegacyCardConfigurationSerializer.deserialize(json)

        assertEquals(original, deserialized)
    }

    @Test
    fun roundTrip_serializeAndDeserialize_preservesData() {
        val original =
            listOf(
                CardConfiguration(CardId.SLEEP_SCORE, isVisible = true, position = 0),
                CardConfiguration(CardId.HRV, isVisible = false, position = 1),
                CardConfiguration(CardId.RESTING_HR, isVisible = true, position = 2),
            )

        val json = LegacyCardConfigurationSerializer.serialize(original)
        val deserialized = LegacyCardConfigurationSerializer.deserialize(json)

        assertEquals(original, deserialized)
    }
}
