package app.readylytics.health.data.backup

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.audit.AuditEvent
import app.readylytics.health.core.model.domain.audit.AuditTrailRepository
import app.readylytics.health.core.model.domain.backup.BackupFileInfo
import app.readylytics.health.core.model.domain.backup.BackupLocation
import app.readylytics.health.core.model.domain.backup.HealthDataSnapshotInspector
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.crashreport.CachePrune
import app.readylytics.health.data.security.EncryptionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import java.io.File
import java.io.FileOutputStream
import java.time.Clock
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalBackupManager
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val userPreferencesReader: UserPreferencesReader,
        private val backupSnapshotExporter: BackupSnapshotExporter,
        private val encryptionManager: EncryptionManager,
        private val auditTrailRepository: AuditTrailRepository,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val clock: Clock,
        private val backupStoreFactory: BackupStoreFactory = DefaultBackupStoreFactory(context),
        private val snapshotInspector: HealthDataSnapshotInspector,
        private val backupRotationService: BackupRotationService? = null,
    ) {
        private val defaultBackupDir = File(context.filesDir, "backups")

        suspend fun createBackup(): Result<File?> =
            withContext(ioDispatcher) {
                var tempZipFile: File? = null
                var tempVerifyZipFile: File? = null
                try {
                    val prefs = userPreferencesReader.userPreferences.first()
                    val customUri = prefs.backupDirectoryUri?.toUri()
                    val store = backupStoreFactory.create(customUri)

                    val timestamp =
                        Instant.now(clock).atZone(clock.zone).format(FILENAME_FORMATTER)
                    val opId = UUID.randomUUID().toString()
                    val stagingDir = File(context.cacheDir, CachePrune.BACKUP_STAGING_DIR).apply { mkdirs() }
                    val tempZipFilename = "backup_${timestamp}_$opId.zip"
                    val publishedZipFilename = "backup_$timestamp.zip"

                    // 1. Fetch and decrypt backup password
                    val password =
                        prefs.backupPasswordHash?.let { hash ->
                            encryptionManager.decrypt(hash)
                        } ?: error("Backup password not set")

                    // 2. Stream encrypted snapshot directly to staging (no plaintext JSON on disk)
                    val zipFile = File(stagingDir, tempZipFilename)
                    tempZipFile = zipFile
                    backupSnapshotExporter.captureEncrypted(zipFile, password.toCharArray())

                    // 3. Publish to store and verify read-back
                    val verifyFile = File(stagingDir, "verify_${timestamp}_$opId.zip")
                    tempVerifyZipFile = verifyFile
                    publishAndVerify(
                        store = store,
                        tempZipFile = zipFile,
                        zipFilename = publishedZipFilename,
                        password = password,
                        verifyFile = verifyFile,
                        customUri = customUri,
                    )

                    // 4. Prune old backups from the selected store only after verified publication
                    store.prune(RETENTION_PERIOD_MS)

                    val finalFile = if (customUri != null) null else File(defaultBackupDir, publishedZipFilename)

                    auditTrailRepository.appendBestEffort(
                        "LocalBackupManager",
                        AuditEvent(
                            type = AuditEvent.Type.BACKUP_CREATED,
                            occurredAt = Instant.now(clock),
                            detail = null,
                        ),
                    )
                    Result.success(finalFile)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The UI turns this into a bare "Backup failed"; without a log the cause
                    // never reaches logcat and the failure is undiagnosable on a real device.
                    logE("LocalBackupManager", e) { "createBackup failed" }
                    Result.failure(e)
                } finally {
                    tempZipFile?.delete()
                    tempVerifyZipFile?.delete()
                }
            }

        suspend fun deleteBackup(uri: Uri): Result<Unit> =
            withContext(ioDispatcher) {
                try {
                    val store = backupStoreFactory.create(uri)
                    store.delete(BackupLocation(uri.toString()))
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logE("LocalBackupManager", e) { "deleteBackup failed for $uri" }
                    Result.failure(e)
                }
            }

        suspend fun rotatePassword(newPassword: String): Result<Unit> =
            backupRotationService?.rotatePassword(newPassword) ?: Result.success(Unit)

        suspend fun listBackups(): List<BackupFileInfo> =
            withContext(ioDispatcher) {
                val prefs = userPreferencesReader.userPreferences.first()
                val customUri = prefs.backupDirectoryUri?.toUri()
                val store = backupStoreFactory.create(customUri)
                store.list()
            }

        private suspend fun publishAndVerify(
            store: BackupStore,
            tempZipFile: File,
            zipFilename: String,
            password: String,
            verifyFile: File,
            customUri: Uri?,
        ) {
            store.publish(tempZipFile, zipFilename)
            val publishedLocation =
                store.list().firstOrNull { it.name == zipFilename }?.location
                    ?: if (customUri == null) {
                        BackupLocation(Uri.fromFile(File(defaultBackupDir, zipFilename)).toString())
                    } else {
                        error("Published backup not found in store: $zipFilename")
                    }

            try {
                verifyPublishedBackup(store, publishedLocation, password, verifyFile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                try {
                    store.delete(publishedLocation)
                } catch (_: Exception) {
                    // best-effort cleanup of unverified published archive
                }
                throw e
            }
        }

        private suspend fun verifyPublishedBackup(
            store: BackupStore,
            location: BackupLocation,
            password: String,
            tempVerifyFile: File,
        ) {
            store.read(location).use { input ->
                FileOutputStream(tempVerifyFile).use { output ->
                    input.copyTo(output)
                }
            }
            ZipFile(tempVerifyFile, password.toCharArray()).use { zip ->
                val header =
                    zip.fileHeaders.firstOrNull { it.fileName.endsWith(".json") }
                        ?: error("No JSON file found in backup ZIP")
                zip.getInputStream(header).use { jsonStream ->
                    snapshotInspector.validate(jsonStream)
                }
            }
        }

        companion object {
            private val FILENAME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")
            private const val RETENTION_PERIOD_MS = 7L * 24 * 60 * 60 * 1000
        }
    }
