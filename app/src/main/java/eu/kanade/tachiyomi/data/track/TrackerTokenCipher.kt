// KMK -->
package eu.kanade.tachiyomi.data.track

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts tracker tokens before they are saved in preferences. Stored values start with [PREFIX]; any other value
 * is an older plain token and is read as is, then encrypted the next time it is saved.
 */
interface TrackerTokenCipher {
    /** Returns the stored form of [plain], or null when it can't be encrypted. */
    fun encrypt(plain: String): String?

    /** Returns the plain token, or null when [stored] can't be decrypted. */
    fun decrypt(stored: String): String?

    companion object {
        const val PREFIX = "kmkenc1:"

        fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

        /** [plain] in its encrypted form, or null if the device can't encrypt it. A token is never stored as plain text. */
        fun store(cipher: TrackerTokenCipher, plain: String): String? = cipher.encrypt(plain)

        /** Reads a stored token in either form. */
        fun restore(cipher: TrackerTokenCipher, stored: String): String? =
            if (isEncrypted(stored)) cipher.decrypt(stored) else stored
    }
}

/** AES-GCM with a key that never leaves the Android Keystore. */
class KeystoreTrackerTokenCipher(private val alias: String) : TrackerTokenCipher {

    override fun encrypt(plain: String): String? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        TrackerTokenCipher.PREFIX + Base64.getEncoder().encodeToString(sealed)
    } catch (e: Exception) {
        logcat(LogPriority.WARN) { "KMK tracker token: encryption unavailable (${e::class.simpleName})" }
        null
    }

    override fun decrypt(stored: String): String? = try {
        val sealed = Base64.getDecoder().decode(stored.removePrefix(TrackerTokenCipher.PREFIX))
        val iv = sealed.copyOfRange(0, IV_SIZE)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        }
        String(cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE), Charsets.UTF_8)
    } catch (e: Exception) {
        // A restored backup from another device, or a cleared Keystore. The user signs in again.
        logcat(LogPriority.WARN) { "KMK tracker token: can't decrypt (${e::class.simpleName})" }
        null
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
    }
}
// KMK <--
