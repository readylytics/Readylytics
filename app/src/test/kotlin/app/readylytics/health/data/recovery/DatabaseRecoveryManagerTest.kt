package app.readylytics.health.data.recovery

import app.readylytics.health.core.model.domain.migration.DatabaseResetter
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.sync.HealthChangeTokenStore
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.data.security.EncryptionManager
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.security.GeneralSecurityException

class DatabaseRecoveryManagerTest {
    private val resetter = mockk<DatabaseResetter>()
    private val tokenStore = mockk<HealthChangeTokenStore>(relaxed = true)
    private val checkpointStore = mockk<ResyncCheckpointStore>(relaxed = true)
    private val settings = mockk<SettingsRepository>(relaxed = true)
    private val encryption = mockk<EncryptionManager>(relaxed = true)

    private val manager =
        DatabaseRecoveryManager(
            resetter,
            tokenStore,
            checkpointStore,
            settings,
            encryption,
            Dispatchers.Unconfined,
        )

    @Before
    fun setUp() {
        every { encryption.isKeysetReadable() } returns true
        every { resetter.reset() } returns Unit
    }

    @Test
    fun `reset forgets what was synced, so the next sync imports everything again`() =
        runTest {
            manager.reset()

            coVerifyOrder {
                tokenStore.clearAll()
                checkpointStore.clear()
                settings.updateLastSyncTimestamp(0L)
                resetter.reset()
            }
        }

    @Test
    fun `a readable keyset is kept`() =
        runTest {
            manager.reset()

            verify(exactly = 0) { encryption.replaceKeyset() }
        }

    @Test
    fun `reset replaces an unreadable keyset before it deletes the database`() =
        runTest {
            every { encryption.isKeysetReadable() } returns false

            manager.reset()

            coVerifyOrder {
                encryption.replaceKeyset()
                resetter.reset()
            }
        }

    @Test
    fun `nothing is deleted when no working keyset can be made`() {
        every { encryption.isKeysetReadable() } returns false
        every { encryption.replaceKeyset() } throws GeneralSecurityException("no keystore")

        assertThrows(GeneralSecurityException::class.java) { runTest { manager.reset() } }

        verify(exactly = 0) { resetter.reset() }
        coVerify(exactly = 0) { tokenStore.clearAll() }
    }

    @Test
    fun `a reset that leaves the database unusable is reported`() {
        every { resetter.reset() } throws IOException("busy")

        assertThrows(IOException::class.java) { runTest { manager.reset() } }
    }
}
