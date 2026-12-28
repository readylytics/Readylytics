package app.readylytics.health.core.testing

import app.readylytics.health.core.model.domain.security.EncryptionManager

/** Returns its input unchanged in both directions. */
class FakeEncryptionManager : EncryptionManager {
    override fun encrypt(plaintext: String): String = plaintext

    override fun decrypt(ciphertext: String): String? = ciphertext
}
