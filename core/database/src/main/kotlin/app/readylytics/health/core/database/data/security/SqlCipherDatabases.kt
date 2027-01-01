package app.readylytics.health.core.database.data.security

import app.readylytics.health.core.model.domain.util.logW
import java.io.File

// SQLCipher 4 default; pinned explicitly so a freshly-ATTACHed database (which uses
// the library's current default) and a reopened one (via the legacy
// openOrCreateDatabase overloads, which can default to an older compatibility level)
// always agree on page size / KDF / HMAC settings.
private const val CIPHER_COMPATIBILITY = 4

internal val CIPHER_COMPATIBILITY_HOOK =
    object : net.zetetic.database.sqlcipher.SQLiteDatabaseHook {
        override fun preKey(connection: net.zetetic.database.sqlcipher.SQLiteConnection) {
            connection.execute("PRAGMA cipher_compatibility = $CIPHER_COMPATIBILITY", null, null)
        }

        override fun postKey(connection: net.zetetic.database.sqlcipher.SQLiteConnection) = Unit
    }

private val libraryLock = Any()
private var libraryLoaded = false

internal fun ensureNativeLibraryLoaded() {
    synchronized(libraryLock) {
        if (libraryLoaded) return
        try {
            System.loadLibrary("sqlcipher")
        } catch (e: UnsatisfiedLinkError) {
            logW("SqlCipherKeyManager", e) {
                "Could not load sqlcipher library via System.loadLibrary"
            }
        }
        libraryLoaded = true
    }
}

/**
 * The key in the raw-hex form (`x'...'`) that skips SQLCipher's own key derivation. It must be passed
 * as bytes: the String overloads derive a key from the literal text instead, silently opening with
 * the wrong one.
 */
internal fun ByteArray.toSqlCipherPassword(): ByteArray =
    "x'${joinToString("") { "%02x".format(it.toInt() and 0xFF) }}'".encodeToByteArray()

/** Opens [dbFile], creating it if necessary, in the same WAL mode Room uses. */
internal fun openWritableDatabase(
    dbFile: File,
    rawKey: ByteArray,
): net.zetetic.database.sqlcipher.SQLiteDatabase {
    // The convenience openOrCreateDatabase() overloads hardcode CREATE_IF_NECESSARY
    // only, so every open runs setWalModeFromConfiguration() without the WAL flag and
    // forcibly resets journal_mode back to the default (delete) -- even if a previous
    // session had explicitly set WAL. Passing ENABLE_WRITE_AHEAD_LOGGING here makes
    // WAL mode stick across every reopen, matching Room's own WRITE_AHEAD_LOGGING config.
    return net.zetetic.database.sqlcipher.SQLiteDatabase
        .openDatabase(
            dbFile.absolutePath,
            rawKey.toSqlCipherPassword(),
            null,
            net.zetetic.database.sqlcipher.SQLiteDatabase.CREATE_IF_NECESSARY or
                net.zetetic.database.sqlcipher.SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
            null,
            CIPHER_COMPATIBILITY_HOOK,
        )
}
