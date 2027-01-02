package app.readylytics.health.data.security

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import app.readylytics.health.core.model.domain.util.logW
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages encryption and decryption using Google Tink.
 * Uses Android Keystore for master key protection.
 */
@Singleton
class EncryptionManager
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val masterKeyProvisioner: MasterKeyProvisioner,
    ) : app.readylytics.health.core.model.domain.security.EncryptionManager {
        init {
            AeadConfig.register()
        }

        private val aead: Aead by lazy {
            val alias = keyAliasForVersion(CURRENT_KEY_VERSION)
            try {
                masterKeyProvisioner.ensureCreated(alias)
                AndroidKeysetManager
                    .Builder()
                    .withSharedPref(context, KEYSET_NAME, PREF_FILE_NAME)
                    .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                    .withMasterKeyUri(masterKeyUriForVersion(CURRENT_KEY_VERSION))
                    .build()
                    .keysetHandle
                    .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            } catch (e: Exception) {
                when (e) {
                    is GeneralSecurityException, is IOException -> {
                        logW(
                            "EncryptionManager",
                            e,
                        ) { "Versioned keyset unreadable; falling back to legacy master key" }
                        AndroidKeysetManager
                            .Builder()
                            .withSharedPref(context, KEYSET_NAME, PREF_FILE_NAME)
                            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                            .withMasterKeyUri("android-keystore://master_key")
                            .build()
                            .keysetHandle
                            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
                    }
                    else -> throw e
                }
            }
        }

        /**
         * False when the stored keyset can no longer be opened, for example because the Keystore was
         * cleared. What it encrypted is then lost for good. A Keystore that does not work at all
         * throws instead, because a new keyset would not help.
         */
        fun isKeysetReadable(): Boolean =
            try {
                aead
                true
            } catch (e: GeneralSecurityException) {
                logW("EncryptionManager", e) { "Keyset unreadable" }
                false
            } catch (e: IOException) {
                logW("EncryptionManager", e) { "Keyset unreadable" }
                false
            }

        /** Replaces the keyset and its master key. Throws when the new one does not work either. */
        fun replaceKeyset() {
            masterKeyProvisioner.delete(keyAliasForVersion(CURRENT_KEY_VERSION))
            context
                .getSharedPreferences(PREF_FILE_NAME, Context.MODE_PRIVATE)
                .edit(commit = true) { remove(KEYSET_NAME) }
            aead
        }

        /**
         * Encrypts a string and returns a Base64 encoded ciphertext.
         */
        override fun encrypt(plaintext: String): String {
            val ciphertext = aead.encrypt(plaintext.toByteArray(Charsets.UTF_8), null)
            return Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        }

        /**
         * Decrypts a Base64 encoded ciphertext and returns the original string.
         */
        override fun decrypt(ciphertext: String): String? =
            try {
                val decoded = Base64.decode(ciphertext, Base64.NO_WRAP)
                val plaintext = aead.decrypt(decoded, null)
                String(plaintext, Charsets.UTF_8)
            } catch (e: GeneralSecurityException) {
                logW("EncryptionManager", e) { "Decryption failed; returning null" }
                null
            } catch (e: IllegalArgumentException) {
                logW("EncryptionManager", e) { "Base64 decoding failed; returning null" }
                null
            }

        companion object {
            private const val KEYSET_NAME = "master_keyset"
            private const val PREF_FILE_NAME = "master_key_preference"
            internal const val CURRENT_KEY_VERSION = 1

            fun keyAliasForVersion(version: Int): String = "readylytics_master_key_v$version"

            fun masterKeyUriForVersion(version: Int): String = "android-keystore://${keyAliasForVersion(version)}"
        }
    }
