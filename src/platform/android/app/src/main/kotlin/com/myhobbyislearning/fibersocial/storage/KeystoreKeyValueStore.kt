package com.myhobbyislearning.fibersocial.storage

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.debug.describeException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM with a key that lives in the `AndroidKeyStore` and never leaves it. The key name
 * is [keyAlias]; it is created on first use. Output is `iv || ciphertext+tag`.
 *
 * The entry key goes in as associated data, so a ciphertext copied to another entry fails to
 * decrypt.
 */
internal class KeystoreCipher(private val keyAlias: String) {

    fun encrypt(entryKey: String, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(entryKey.toByteArray(Charsets.UTF_8))
        return cipher.iv + cipher.doFinal(plain)
    }

    fun decrypt(entryKey: String, sealed: ByteArray): ByteArray {
        require(sealed.size > IV_BYTES) { "sealed value too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        cipher.updateAAD(entryKey.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    @Synchronized
    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/**
 * [KeyValueStore] that keeps each value encrypted by a [KeystoreCipher] inside plain [prefs].
 * An entry that does not decrypt reads as missing and is removed.
 */
internal class KeystoreKeyValueStore(
    private val prefs: SharedPreferences,
    private val cipher: KeystoreCipher,
) : KeyValueStore {

    override suspend fun getString(key: String): String? = readString(key)

    override suspend fun putString(key: String, value: String) {
        writeString(key, value, synchronous = false)
    }

    override suspend fun remove(key: String) {
        prefs.edit { remove(key) }
    }

    internal fun contains(key: String): Boolean = prefs.contains(key)

    /**
     * With [synchronous] it uses `commit` and returns its result, so the migration knows the
     * value is on disk before it deletes the old file. That is why `ApplySharedPref` and `UseKtx` are off here (the ktx `edit` hides the result of `commit`).
     */
    @SuppressLint("ApplySharedPref", "UseKtx")
    internal fun writeString(key: String, value: String, synchronous: Boolean): Boolean {
        val sealed = Base64.encodeToString(cipher.encrypt(key, value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        val edit = prefs.edit().putString(key, sealed)
        if (synchronous) return edit.commit()
        edit.apply()
        return true
    }

    private fun readString(key: String): String? {
        val sealed = prefs.getString(key, null) ?: return null
        return try {
            String(cipher.decrypt(key, Base64.decode(sealed, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            DebugLog.log("stored value unreadable (${describeException(e)}); removing it")
            prefs.edit { remove(key) }
            null
        }
    }
}
