package app.readylytics.health.core.database.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
class RestoreInventoryValidatorTest {
    private val validator = RestoreInventoryValidator()

    @Test
    fun `preferences are returned as raw JSON wherever they appear`() {
        val preferences = """{"goalSleepHours":8.5,"name":"a \"quoted\" value","nested":{"list":[1,true,null]}}"""

        assertEquals(preferences, read("""{"schemaVersion":23,"workouts":[{"id":"w"}],"preferences":$preferences}"""))
        assertEquals(preferences, read("""{"preferences":$preferences,"workouts":[]}"""))
    }

    @Test
    fun `a document without preferences yields null`() {
        assertNull(read("""{"schemaVersion":23,"workouts":[]}"""))
    }

    @Test
    fun `both readers close the stream`() {
        val closed = mutableListOf<String>()

        validator.readPreferencesJson(stream("""{"preferences":{}}""") { closed += "preferences" })
        runCatching { validator.validate(stream("""{"schemaVersion":4}""") { closed += "validate" }) }

        assertEquals(listOf("preferences", "validate"), closed)
    }

    @Test
    fun `a version newer than the database is refused`() {
        val version = BackupSchemaPolicy.MAX_SUPPORTED_VERSION + 1

        val error = runCatching { validator.validate(stream("""{"schemaVersion":$version}""")) }.exceptionOrNull()

        assertTrue("$error", error is IllegalArgumentException)
    }

    private fun read(document: String): String? = validator.readPreferencesJson(stream(document))

    private fun stream(
        text: String,
        onClose: () -> Unit = {},
    ) = object : ByteArrayInputStream(text.toByteArray()) {
        override fun close() = onClose()
    }
}
