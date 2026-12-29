package app.readylytics.health.core.database.data.backup

import android.util.JsonReader
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.StringReader

@RunWith(RobolectricTestRunner::class)
class JsonReaderExtensionsTest {
    @Test
    fun streamingParser_reemitsStringsWithoutRawJsonControlCharacters() {
        val controlCharacters = (0x00..0x1f).map { it.toChar() }.joinToString("")
        val source = JSONObject().put("value", controlCharacters).toString()
        val reader = JsonReader(StringReader(source))
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val reemitted = readNextObjectAsString(json, reader)

        assertTrue(reemitted.none { it.code in 0x00..0x1f })
    }
}
