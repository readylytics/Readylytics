package app.readylytics.health.data.recovery

import android.net.Uri
import app.readylytics.health.core.model.domain.backup.RestoreResult
import app.readylytics.health.core.model.domain.backup.WrongBackupPasswordException
import app.readylytics.health.core.model.domain.migration.DatabaseResetter
import app.readylytics.health.core.model.domain.preferences.BackupSettings
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.sync.HealthChangeTokenStore
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.data.backup.LocalRestoreManager
import app.readylytics.health.data.security.EncryptionManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
    private val backupSettings = mockk<BackupSettings>(relaxed = true)
    private val encryption = mockk<EncryptionManager>(relaxed = true)
    private val restoreManager = mockk<LocalRestoreManager>()
    private val backup = mockk<Uri>()
    private var isLocked = true

    private val manager =
        DatabaseRecoveryManager(
            resetter,
            tokenStore,
            checkpointStore,
            settings,
            backupSettings,
            encryption,
            restoreManager,
            Dispatchers.Unconfined,
        )

    @Before
    fun setUp() {
        every { encryption.isKeysetReadable() } returns true
        every { resetter.needsReset() } answers { isLocked }
        every { resetter.reset() } answers { isLocked = false }
        coEvery { restoreManager.validate(any(), any()) } returns Result.success(mockk())
        coEvery { restoreManager.applyRestore(any(), any()) } returns RestoreResult.SuccessRequiresRestart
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
    fun `a readable keyset and the saved backup password are kept`() =
        runTest {
            manager.reset()

            verify(exactly = 0) { encryption.replaceKeyset() }
            coVerify(exactly = 0) { backupSettings.updateBackupPasswordHash(any()) }
        }

    @Test
    fun `restore replaces an unreadable keyset before it deletes the database`() =
        runTest {
            every { encryption.isKeysetReadable() } returns false

            manager.restore(backup, "secret")

            coVerifyOrder {
                restoreManager.validate(backup, "secret")
                backupSettings.updateBackupPasswordHash(null)
                encryption.replaceKeyset()
                resetter.reset()
                restoreManager.applyRestore(backup, "secret")
            }
        }

    @Test
    fun `nothing is deleted when no working keyset can be made`() {
        every { encryption.isKeysetReadable() } returns false
        every { encryption.replaceKeyset() } throws GeneralSecurityException("no keystore")

        assertThrows(GeneralSecurityException::class.java) { runTest { manager.restore(backup, "secret") } }

        verify(exactly = 0) { resetter.reset() }
        coVerify(exactly = 0) { tokenStore.clearAll() }
    }

    @Test
    fun `a reset that leaves the database unusable is reported`() {
        every { resetter.reset() } throws IOException("busy")

        assertThrows(IOException::class.java) { runTest { manager.reset() } }
    }

    @Test
    fun `restore deletes nothing when the archive does not validate`() =
        runTest {
            val wrongPassword = WrongBackupPasswordException()
            coEvery { restoreManager.validate(backup, "guess") } returns Result.failure(wrongPassword)

            assertEquals(RestoreResult.Failure(wrongPassword), manager.restore(backup, "guess"))

            verify(exactly = 0) { resetter.reset() }
            coVerify(exactly = 0) { tokenStore.clearAll() }
            coVerify(exactly = 0) { restoreManager.applyRestore(any(), any()) }
        }

    @Test
    fun `restore validates, then resets, then imports`() =
        runTest {
            assertEquals(RestoreResult.SuccessRequiresRestart, manager.restore(backup, "secret"))

            coVerifyOrder {
                restoreManager.validate(backup, "secret")
                resetter.reset()
                restoreManager.applyRestore(backup, "secret")
            }
        }

    @Test
    fun `a second attempt after a failed import does not delete the open database`() =
        runTest {
            coEvery { restoreManager.applyRestore(any(), any()) } returns
                RestoreResult.Failure(IOException("disk full")) andThen RestoreResult.SuccessRequiresRestart

            manager.restore(backup, null)
            manager.restore(backup, null)

            verify(exactly = 1) { resetter.reset() }
        }
}
