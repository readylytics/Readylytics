package app.readylytics.health.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import app.readylytics.health.core.model.domain.security.EncryptionInitException
import app.readylytics.health.core.model.domain.util.logW
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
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
        private val keyMetadataStore: KeyMetadataStore,
    ) : app.readylytics.health.core.model.domain.security.EncryptionManager {
        init {
            AeadConfig.register()
        }

        private val aead: Aead by lazy {
            val alias = keyAliasForVersion(CURRENT_KEY_VERSION)
            try {
                ensureMasterKeyCreated(alias)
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

        private fun ensureMasterKeyCreated(alias: String) {
            if (isJvmTest()) return

            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(alias)) {
                return
            }

            try {
                generateKey(alias, useStrongBox = true)
                keyMetadataStore.setCurrentKey(CURRENT_KEY_VERSION, strongBoxBacked = true)
            } catch (e: Exception) {
                when (e) {
                    is GeneralSecurityException, is ProviderException -> fallbackNonStrongBoxKey(alias, e)
                    else -> throw e
                }
            }
        }

        private fun fallbackNonStrongBoxKey(
            alias: String,
            cause: Exception,
        ) {
            logW("EncryptionManager", cause) { "StrongBox key generation failed; retrying without StrongBox" }
            try {
                generateKey(alias, useStrongBox = false)
                keyMetadataStore.setCurrentKey(CURRENT_KEY_VERSION, strongBoxBacked = false)
            } catch (ex: Exception) {
                when (ex) {
                    is GeneralSecurityException, is ProviderException ->
                        throw EncryptionInitException("Failed to generate master key", ex)
                    else -> throw ex
                }
            }
        }

        private fun generateKey(
            alias: String,
            useStrongBox: Boolean,
        ) {
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val builder =
                KeyGenParameterSpec
                    .Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P && useStrongBox) {
                builder.setIsStrongBoxBacked(true)
            }

            keyGenerator.init(builder.build())
            keyGenerator.generateKey()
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
            deleteMasterKey(keyAliasForVersion(CURRENT_KEY_VERSION))
            context
                .getSharedPreferences(PREF_FILE_NAME, Context.MODE_PRIVATE)
                .edit(commit = true) { remove(KEYSET_NAME) }
            aead
        }

        private fun deleteMasterKey(alias: String) {
            if (isJvmTest()) return
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        }

        private fun isJvmTest(): Boolean =
            System.getProperty("java.runtime.name")?.contains("Android", ignoreCase = true) == false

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
            private const val CURRENT_KEY_VERSION = 1

            fun keyAliasForVersion(version: Int): String = "readylytics_master_key_v$version"

            fun masterKeyUriForVersion(version: Int): String = "android-keystore://${keyAliasForVersion(version)}"
        }
    }
