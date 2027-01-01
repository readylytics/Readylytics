package app.readylytics.health.core.database.data.migration

import android.content.Context
import app.readylytics.health.core.database.data.security.SqlCipherKeyManager
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.migration.DatabaseResetter
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class SqlCipherDatabaseResetter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val keyManager: SqlCipherKeyManager,
        private val readinessGate: DatabaseReadinessGate,
    ) : DatabaseResetter {
        override fun needsReset(): Boolean =
            keyManager.isKeyCorrupted.value || readinessGate.inspect() == DatabaseReadiness.KeyCorrupted

        override fun reset() {
            readinessGate.invalidate()
            keyManager.resetKeyAndDatabase(context.getDatabasePath(DatabaseReadinessGate.DATABASE_NAME))
            check(readinessGate.inspect() == DatabaseReadiness.Ready) { "Database is not usable after a reset" }
        }
    }
