package app.readylytics.health.core.database.di

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import app.readylytics.health.core.database.data.local.DatabaseMigrations
import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.database.data.local.RoomTransactionRunner
import app.readylytics.health.core.database.data.local.RoomWalDiagnostics
import app.readylytics.health.core.database.data.migration.DatabaseReadinessGate
import app.readylytics.health.core.database.data.migration.SqlCipherDatabaseResetter
import app.readylytics.health.core.database.data.security.AndroidKeystoreKeyProvider
import app.readylytics.health.core.database.data.security.KeyProvider
import app.readylytics.health.core.database.data.security.SqlCipherKeyManager
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import app.readylytics.health.core.model.domain.migration.DatabaseResetter
import app.readylytics.health.core.model.domain.repository.TransactionRunner
import app.readylytics.health.core.model.domain.repository.WalDiagnostics
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DatabaseModule {
    @Binds
    abstract fun bindTransactionRunner(impl: RoomTransactionRunner): TransactionRunner

    @Binds
    abstract fun bindWalDiagnostics(impl: RoomWalDiagnostics): WalDiagnostics

    @Binds
    abstract fun bindKeyProvider(impl: AndroidKeystoreKeyProvider): KeyProvider

    @Binds
    abstract fun bindDatabaseResetter(impl: SqlCipherDatabaseResetter): DatabaseResetter

    companion object {
        @Provides
        @Singleton
        fun provideDatabase(
            @ApplicationContext context: Context,
            sqlCipherKeyManager: SqlCipherKeyManager,
            databaseReadinessGate: DatabaseReadinessGate,
        ): HealthDatabase {
            requireDatabaseReady(databaseReadinessGate)

            val isDebug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val oldPolicy =
                if (isDebug) {
                    val current = StrictMode.getThreadPolicy()
                    StrictMode.setThreadPolicy(
                        StrictMode.ThreadPolicy
                            .Builder(current)
                            .detectDiskReads()
                            .detectDiskWrites()
                            .penaltyDeath()
                            .build(),
                    )
                    current
                } else {
                    null
                }

            try {
                val builder =
                    Room
                        .databaseBuilder<HealthDatabase>(context, "health_dashboard.db")
                        .openHelperFactory(sqlCipherKeyManager.getOrCreateFactory())
                        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                        .setQueryCoroutineContext(Dispatchers.IO)

                DatabaseMigrations.all.forEach { builder.addMigrations(it) }

                builder.addCallback(
                    object : RoomDatabase.Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            db.execSQL("INSERT OR IGNORE INTO health_mutation_state VALUES (1, 0, NULL, NULL, 0)")
                        }

                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            db.execSQL("PRAGMA synchronous = NORMAL")
                            db.execSQL("PRAGMA foreign_keys = ON")
                        }
                    },
                )

                return builder.build()
            } finally {
                if (oldPolicy != null) {
                    StrictMode.setThreadPolicy(oldPolicy)
                }
            }
        }
    }
}

fun requireDatabaseReady(databaseReadinessGate: DatabaseReadinessGate) {
    check(databaseReadinessGate.readiness.value == DatabaseReadiness.Ready) {
        "HealthDatabase cannot open before the external v7 migration is complete"
    }
}
