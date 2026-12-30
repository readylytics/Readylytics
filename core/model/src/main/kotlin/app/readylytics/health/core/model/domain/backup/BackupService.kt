package app.readylytics.health.core.model.domain.backup

import kotlinx.coroutines.flow.StateFlow

interface BackupService {
    val operationState: StateFlow<BackupOperationState>

    suspend fun createBackup(): Result<Unit>

    suspend fun listBackups(): List<BackupFileInfo>

    suspend fun deleteBackup(location: BackupLocation): Result<Unit>

    suspend fun rotatePassword(newPassword: String): Result<Unit>

    /** Whether [candidate] is the current backup password. Without a password, only an empty one matches. */
    suspend fun verifyPassword(candidate: String): Boolean

    suspend fun reencryptBackups(
        oldPassword: String?,
        newPassword: String,
    ): Result<Unit>
}
