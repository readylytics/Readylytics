package app.readylytics.health.data.preferences.settingsfile

import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import app.readylytics.health.core.model.di.IoDispatcher
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Removes what the retired health data backup left inside the app: its schedule, the archives only the
 * app could reach, and its access to the folder the user chose. Archives in that folder are not touched.
 */
class RetiredBackupCleanup
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val workManager: Lazy<WorkManager>,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        suspend fun run() =
            withContext(ioDispatcher) {
                workManager.get().cancelUniqueWork("local_backup_periodic")
                RETIRED_FILES.forEach { File(context.filesDir, it).deleteRecursively() }
                // Backup was the only feature that kept access to a folder.
                context.contentResolver.persistedUriPermissions.forEach { permission ->
                    var flags = 0
                    if (permission.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    if (permission.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    context.contentResolver.releasePersistableUriPermission(permission.uri, flags)
                }
            }

        private companion object {
            val RETIRED_FILES =
                listOf("backups", "backup_rotation_journal.enc", "restore_operation_journal.enc")
        }
    }
