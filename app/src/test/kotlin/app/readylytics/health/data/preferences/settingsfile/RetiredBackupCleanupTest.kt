package app.readylytics.health.data.preferences.settingsfile

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.UriPermission
import android.net.Uri
import androidx.work.WorkManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals

class RetiredBackupCleanupTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val resolver = mockk<ContentResolver>(relaxed = true)
    private val context =
        mockk<Context> {
            every { filesDir } answers { folder.root }
            every { contentResolver } returns resolver
        }
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val cleanup = RetiredBackupCleanup(context, { workManager }, Dispatchers.Unconfined)

    @Test
    fun `removes the backup job and what it stored inside the app, and nothing else`() =
        runTest {
            File(folder.root, "backups").apply { mkdirs() }.resolve("backup_1.zip").writeText("zip")
            File(folder.root, "backup_rotation_journal.enc").writeText("journal")
            File(folder.root, "datastore").apply { mkdirs() }.resolve("user_preferences.pb").writeText("settings")
            every { resolver.persistedUriPermissions } returns emptyList()

            cleanup.run()
            cleanup.run()

            verify { workManager.cancelUniqueWork("local_backup_periodic") }
            assertEquals(listOf("datastore"), folder.root.list()?.toList())
        }

    @Test
    fun `gives up access to the chosen folder without touching its files`() =
        runTest {
            val backupFolder = mockk<Uri>()
            val permission =
                mockk<UriPermission> {
                    every { uri } returns backupFolder
                    every { isReadPermission } returns true
                    every { isWritePermission } returns true
                }
            every { resolver.persistedUriPermissions } returns listOf(permission)

            cleanup.run()

            verify {
                resolver.releasePersistableUriPermission(
                    backupFolder,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            verify(exactly = 0) { resolver.delete(any(), any(), any()) }
        }
}
