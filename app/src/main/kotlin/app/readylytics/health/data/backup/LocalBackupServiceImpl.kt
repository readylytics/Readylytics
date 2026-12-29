package app.readylytics.health.data.backup

import android.net.Uri
import androidx.core.net.toUri
import app.readylytics.health.core.model.domain.backup.BackupFileInfo
import app.readylytics.health.core.model.domain.backup.BackupLocation
import app.readylytics.health.core.model.domain.backup.BackupOperationState
import app.readylytics.health.core.model.domain.backup.BackupService
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.security.EncryptionManager
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalBackupServiceImpl
    @Inject
    constructor(
        private val localBackupManager: LocalBackupManager,
        private val backupRotationService: BackupRotationService,
        private val settingsRepo: UserPreferencesReader,
        private val encryptionManager: EncryptionManager,
    ) : BackupService {
        override val operationState: StateFlow<BackupOperationState> =
            backupRotationService.operationState

        override suspend fun createBackup(): Result<Unit> = localBackupManager.createBackup().map { }

        override suspend fun listBackups(): List<BackupFileInfo> = localBackupManager.listBackups()

        override suspend fun deleteBackup(location: BackupLocation): Result<Unit> =
            localBackupManager.deleteBackup(location.toUri())

        override suspend fun rotatePassword(newPassword: String): Result<Unit> =
            backupRotationService.rotatePassword(newPassword)

        override suspend fun verifyPassword(candidate: String): Boolean {
            val stored = settingsRepo.userPreferences.first().backupPasswordHash
            // decrypt returns null when the stored value is unreadable, which then matches nothing.
            return if (stored == null) candidate.isEmpty() else encryptionManager.decrypt(stored) == candidate
        }

        override suspend fun reencryptBackups(
            oldPassword: String?,
            newPassword: String,
        ): Result<Unit> = rotatePassword(newPassword)
    }

private fun BackupLocation.toUri(): Uri = value.toUri()
