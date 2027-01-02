package app.readylytics.health.core.database.data.migration

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.database.data.security.SqlCipherKeyManager
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SqlCipherDatabaseResetterTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dbFile = context.getDatabasePath("health_dashboard.db").apply { parentFile?.mkdirs() }
    private val isKeyCorrupted = MutableStateFlow(true)
    private val keyManager =
        mockk<SqlCipherKeyManager> {
            every { isKeyCorrupted } returns this@SqlCipherDatabaseResetterTest.isKeyCorrupted
        }
    private val gate =
        DatabaseReadinessGate(dbFile) { throw SqlCipherKeyManager.KeyDecryptionException("unreadable") }
    private val resetter = SqlCipherDatabaseResetter(context, keyManager, gate)

    @Test
    fun `reset deletes the database and lets Room open a new one`() {
        dbFile.writeText("encrypted")
        every { keyManager.resetKeyAndDatabase(dbFile) } answers {
            dbFile.delete()
            isKeyCorrupted.value = false
        }
        assertTrue(resetter.needsReset())

        resetter.reset()

        assertEquals(DatabaseReadiness.Ready, gate.readiness.value)
        assertFalse(resetter.needsReset())
        verify(exactly = 1) { keyManager.resetKeyAndDatabase(dbFile) }
    }

    @Test
    fun `reset reports a database that is still unreadable`() {
        dbFile.writeText("encrypted")
        every { keyManager.resetKeyAndDatabase(dbFile) } returns Unit

        assertThrows(IllegalStateException::class.java) { resetter.reset() }
    }
}
