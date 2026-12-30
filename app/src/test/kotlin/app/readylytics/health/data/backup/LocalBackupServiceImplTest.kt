package app.readylytics.health.data.backup

import app.readylytics.health.core.model.domain.backup.BackupOperationState
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.security.EncryptionManager
import app.readylytics.health.core.testing.FakeUserPreferencesReader
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackupServiceImplTest {
    private val settingsRepo = FakeUserPreferencesReader()
    private val encryptionManager = mockk<EncryptionManager>()
    private val service =
        LocalBackupServiceImpl(
            localBackupManager = mockk(),
            backupRotationService =
                mockk { every { operationState } returns MutableStateFlow(BackupOperationState()) },
            settingsRepo = settingsRepo,
            encryptionManager = encryptionManager,
        )

    private fun storePassword(hash: String?) = settingsRepo.update { UserPreferences(backupPasswordHash = hash) }

    @Test
    fun `without a password only an empty candidate matches`() =
        runTest {
            storePassword(null)

            assertTrue(service.verifyPassword(""))
            assertFalse(service.verifyPassword("secret"))
        }

    @Test
    fun `the stored password has to match exactly`() =
        runTest {
            storePassword("hash")
            every { encryptionManager.decrypt("hash") } returns "secret"

            assertTrue(service.verifyPassword("secret"))
            assertFalse(service.verifyPassword("Secret"))
            assertFalse(service.verifyPassword(""))
        }

    @Test
    fun `an unreadable stored password matches nothing`() =
        runTest {
            storePassword("hash")
            every { encryptionManager.decrypt("hash") } returns null

            assertFalse(service.verifyPassword("secret"))
            assertFalse(service.verifyPassword(""))
        }
}
