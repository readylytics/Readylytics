package app.readylytics.health.data.recovery

import android.net.Uri
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.backup.RestoreResult
import app.readylytics.health.core.model.domain.migration.DatabaseResetter
import app.readylytics.health.core.model.domain.preferences.BackupSettings
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.sync.HealthChangeTokenStore
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.data.backup.LocalRestoreManager
import app.readylytics.health.data.security.EncryptionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The two ways out of a database whose key can no longer be read: start empty, or from a backup. */
@Singleton
class DatabaseRecoveryManager
    @Inject
    constructor(
        private val databaseResetter: DatabaseResetter,
        private val changeTokenStore: HealthChangeTokenStore,
        private val checkpointStore: ResyncCheckpointStore,
        private val settingsRepository: SettingsRepository,
        private val backupSettings: BackupSettings,
        private val encryptionManager: EncryptionManager,
        private val restoreManager: LocalRestoreManager,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        /**
         * Deletes the database and everything that describes what it held. Keeping the change tokens
         * or the last sync time would make the next sync ask only for changes, and history would stay
         * empty. The sync state goes first, so an interrupted reset leaves recovery still on offer.
         */
        suspend fun reset() =
            withContext(ioDispatcher + NonCancellable) {
                replaceUnreadableKeyset()
                changeTokenStore.clearAll()
                checkpointStore.clear()
                settingsRepository.updateLastSyncTimestamp(0L)
                databaseResetter.reset()
            }

        /**
         * Whatever cost the database its key usually cost the backup password its key too, and the
         * import encrypts. Runs before anything is deleted, so a Keystore that does not work at all
         * costs nothing. The password goes first: without its key it can neither be used nor changed.
         */
        private suspend fun replaceUnreadableKeyset() {
            if (encryptionManager.isKeysetReadable()) return
            backupSettings.updateBackupPasswordHash(null)
            encryptionManager.replaceKeyset()
        }

        /**
         * Imports [backup]. The unreadable database is deleted only once the whole archive has been
         * validated, so a wrong file or password costs nothing. After a failed import the database is
         * empty but readable, and another attempt skips the reset.
         */
        suspend fun restore(
            backup: Uri,
            password: String?,
        ): RestoreResult {
            restoreManager.validate(backup, password).onFailure { return RestoreResult.Failure(it) }
            return withContext(ioDispatcher + NonCancellable) {
                if (databaseResetter.needsReset()) reset()
                restoreManager.applyRestore(backup, password)
            }
        }
    }
