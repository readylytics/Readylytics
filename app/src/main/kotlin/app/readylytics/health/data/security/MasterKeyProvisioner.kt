package app.readylytics.health.data.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.readylytics.health.core.model.domain.security.EncryptionInitException
import app.readylytics.health.core.model.domain.util.logW
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.inject.Inject
import javax.inject.Singleton

/** Makes sure the Android Keystore key that protects a Tink keyset exists before it is used. */
fun interface MasterKeyProvisioner {
    fun ensureCreated(alias: String)

    /** Only keys that are replaced during recovery need this. */
    fun delete(alias: String) = Unit
}

/** Prefers StrongBox, falls back to the regular Keystore, and records which one holds the key. */
@Singleton
class StrongBoxMasterKeyProvisioner
    @Inject
    constructor(
        private val keyMetadataStore: KeyMetadataStore,
    ) : MasterKeyProvisioner {
        override fun ensureCreated(alias: String) {
            if (keystoreContains(alias)) return
            try {
                generateMasterKey(alias, useStrongBox = true)
                keyMetadataStore.setCurrentKey(EncryptionManager.CURRENT_KEY_VERSION, strongBoxBacked = true)
            } catch (e: GeneralSecurityException) {
                createWithoutStrongBox(alias, e)
            } catch (e: ProviderException) {
                createWithoutStrongBox(alias, e)
            }
        }

        override fun delete(alias: String) = androidKeystore().deleteEntry(alias)

        private fun createWithoutStrongBox(
            alias: String,
            cause: Exception,
        ) {
            logW("EncryptionManager", cause) { "StrongBox key generation failed; retrying without StrongBox" }
            try {
                generateMasterKey(alias, useStrongBox = false)
                keyMetadataStore.setCurrentKey(EncryptionManager.CURRENT_KEY_VERSION, strongBoxBacked = false)
            } catch (e: GeneralSecurityException) {
                throw EncryptionInitException("Failed to generate master key", e)
            } catch (e: ProviderException) {
                throw EncryptionInitException("Failed to generate master key", e)
            }
        }
    }

/** For keys that protect data cheap to lose, such as the log files. */
internal val regularMasterKeyProvisioner =
    MasterKeyProvisioner { alias ->
        if (!keystoreContains(alias)) generateMasterKey(alias, useStrongBox = false)
    }

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val KEY_SIZE_BITS = 256

private fun androidKeystore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

private fun keystoreContains(alias: String): Boolean = androidKeystore().containsAlias(alias)

private fun generateMasterKey(
    alias: String,
    useStrongBox: Boolean,
) {
    val spec =
        KeyGenParameterSpec
            .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && useStrongBox) spec.setIsStrongBoxBacked(true)
    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
        init(spec.build())
        generateKey()
    }
}
