package app.readylytics.health.core.database.data.security

import javax.crypto.SecretKey

/**
 * Abstracts Android KeyStore access so tests can substitute a fake
 * without polluting production security code with runtime-name checks.
 */
interface KeyProvider {
    fun getOrCreateKey(alias: String): SecretKey

    /** Removes the key so that the next [getOrCreateKey] makes a usable one. Does nothing if it is absent. */
    fun deleteKey(alias: String)
}
