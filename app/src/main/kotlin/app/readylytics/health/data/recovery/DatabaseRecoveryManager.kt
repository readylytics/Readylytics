package app.readylytics.health.data.recovery

import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.migration.DatabaseResetter
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.sync.HealthChangeTokenStore
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.data.security.EncryptionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The way out of a database whose key can no longer be read: start empty. Settings are kept. */
@Singleton
class DatabaseRecoveryManager
    @Inject
    constructor(
        private val databaseResetter: DatabaseResetter,
        private val changeTokenStore: HealthChangeTokenStore,
        private val checkpointStore: ResyncCheckpointStore,
        private val settingsRepository: SettingsRepository,
        private val encryptionManager: EncryptionManager,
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
         * Whatever cost the database its key usually cost the keyset for encrypted settings its key too.
         * Runs before anything is deleted, so a Keystore that does not work at all costs nothing.
         */
        private suspend fun replaceUnreadableKeyset() {
            if (encryptionManager.isKeysetReadable()) return
            encryptionManager.replaceKeyset()
        }
    }
