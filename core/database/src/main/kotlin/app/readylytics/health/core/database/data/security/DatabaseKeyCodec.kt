package app.readylytics.health.core.database.data.security

import android.content.SharedPreferences
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the database key in [prefs], encrypted with a Keystore key from [keyProvider]. Callers hold
 * [SqlCipherKeyManager]'s cross-process lock.
 */
internal class DatabaseKeyCodec(
    private val prefs: SharedPreferences,
    private val keyProvider: KeyProvider,
) {
    fun hasStoredKey(): Boolean = prefs.contains(SqlCipherKeyManager.PREF_ENCRYPTED_KEY)

    /**
     * The Keystore service can fail for a moment, for example right after boot. Since a failure here
     * offers the user to delete their database, such faults get a few more attempts first.
     */
    fun decryptKey(): ByteArray {
        repeat(MAX_ATTEMPTS - 1) { attempt ->
            try {
                return decryptKeyOnce()
            } catch (e: AEADBadTagException) {
                throw e
            } catch (e: KeyPermanentlyInvalidatedException) {
                throw e
            } catch (_: GeneralSecurityException) {
                // Retried below; the last attempt reports it.
            } catch (_: ProviderException) {
                // As above.
            }
            Thread.sleep(RETRY_DELAY_MS * (attempt + 1))
        }
        return decryptKeyOnce()
    }

    private fun decryptKeyOnce(): ByteArray {
        val keystoreKey = keyProvider.getOrCreateKey(KEYSTORE_ALIAS)
        val encryptedKeyBase64 =
            prefs.getString(SqlCipherKeyManager.PREF_ENCRYPTED_KEY, null)
                ?: throw IllegalArgumentException("Encrypted key not found in preferences")
        val ivBase64 =
            prefs.getString(SqlCipherKeyManager.PREF_IV, null)
                ?: throw IllegalArgumentException("Encryption IV not found in preferences")

        val encryptedKey = Base64.decode(encryptedKeyBase64, Base64.NO_WRAP)
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keystoreKey, GCMParameterSpec(128, iv))
        return cipher.doFinal(encryptedKey)
    }

    fun generateAndStoreNewKey(): ByteArray {
        val rawKey = ByteArray(32)
        SecureRandom().nextBytes(rawKey)
        try {
            encryptAndStoreKey(rawKey)
            return rawKey.clone()
        } finally {
            rawKey.fill(0)
        }
    }

    private fun encryptAndStoreKey(rawKey: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateKey(KEYSTORE_ALIAS))
        val iv = cipher.iv
        val encryptedKey = cipher.doFinal(rawKey)

        // commit = true: must be durably on disk before the cross-process lock is released,
        // so a losing process's first (post-lock) read of this SharedPreferences file is
        // guaranteed to see it. The default apply() is async and gives no cross-process
        // ordering guarantee -- see SqlCipherKeyManager.withCrossProcessKeyLock.
        prefs.edit(commit = true) {
            putString(SqlCipherKeyManager.PREF_ENCRYPTED_KEY, Base64.encodeToString(encryptedKey, Base64.NO_WRAP))
            putString(SqlCipherKeyManager.PREF_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
        }
    }

    fun clearStoredKey() {
        keyProvider.deleteKey(KEYSTORE_ALIAS)
        prefs.edit(commit = true) {
            remove(SqlCipherKeyManager.PREF_ENCRYPTED_KEY)
            remove(SqlCipherKeyManager.PREF_IV)
        }
    }

    private companion object {
        const val KEYSTORE_ALIAS = "sqlcipher_db_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val MAX_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 100L
    }
}
