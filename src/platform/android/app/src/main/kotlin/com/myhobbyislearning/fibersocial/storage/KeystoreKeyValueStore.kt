package com.myhobbyislearning.fibersocial.storage

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.debug.describeException
import java.security.KeyStore
import javax.crypto.AEADBadTagException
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
 *
 * The app makes several instances with the same alias. They share one lock and one key cache,
 * so two threads cannot both create the key and the Keystore is asked once per alias.
 */
internal open class KeystoreCipher(private val keyAlias: String) {

    open fun encrypt(entryKey: String, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(entryKey.toByteArray(Charsets.UTF_8))
        return cipher.iv + cipher.doFinal(plain)
    }

    open fun decrypt(entryKey: String, sealed: ByteArray): ByteArray {
        require(sealed.size >= IV_BYTES + TAG_BITS / 8) { "sealed value too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        cipher.updateAAD(entryKey.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    /** Forget the cached key, so the next call asks the Keystore again. */
    fun forgetKey() {
        synchronized(keyLock) { keyCache.remove(keyAlias) }
    }

    private fun key(): SecretKey = synchronized(keyLock) {
        keyCache[keyAlias]?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        (existing ?: createKey()).also { keyCache[keyAlias] = it }
    }

    private fun createKey(): SecretKey {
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

    internal companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        private val keyLock = Any()
        private val keyCache = HashMap<String, SecretKey>()

        /** Forget every cached key. Tests call it after they change the fake key store. */
        fun forgetAllKeys() {
            synchronized(keyLock) { keyCache.clear() }
        }
    }
}

/**
 * [KeyValueStore] that keeps each value encrypted by a [KeystoreCipher] inside plain [prefs].
 * A value that can never decrypt again (wrong key, damaged data) reads as missing and is
 * removed. Any other failure (for example a busy Keystore) reads as missing for this call
 * only and keeps the value.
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
        synchronized(prefs) { prefs.edit { remove(key) } }
    }

    internal fun contains(key: String): Boolean = prefs.contains(key)

    internal fun isMigrated(): Boolean = prefs.getBoolean(MIGRATED_MARKER, false)

    /** Writes the marker with `commit` and returns its result. */
    @SuppressLint("ApplySharedPref", "UseKtx")
    internal fun markMigrated(): Boolean = prefs.edit().putBoolean(MIGRATED_MARKER, true).commit()

    /**
     * With [synchronous] it uses `commit` and returns its result, so the migration knows the
     * value is on disk before it deletes the old file. That is why `ApplySharedPref` and
     * `UseKtx` are off here (the ktx `edit` hides the result of `commit`).
     */
    @SuppressLint("ApplySharedPref", "UseKtx")
    internal fun writeString(key: String, value: String, synchronous: Boolean): Boolean {
        val sealed = Base64.encodeToString(cipher.encrypt(key, value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        synchronized(prefs) {
            val edit = prefs.edit().putString(key, sealed)
            if (synchronous) return edit.commit()
            edit.apply()
            return true
        }
    }

    private fun readString(key: String): String? {
        val sealed = prefs.getString(key, null) ?: return null
        // Bad Base64 or a value shorter than the IV plus the tag can never decrypt. Check it
        // here, before the Keystore call, so an IllegalArgumentException from the Keystore is
        // not taken as this.
        val bytes = try {
            Base64.decode(sealed, Base64.NO_WRAP)
        } catch (e: IllegalArgumentException) {
            null
        }
        if (bytes == null || bytes.size < KeystoreCipher.IV_BYTES + KeystoreCipher.TAG_BITS / 8) {
            DebugLog.log("stored value is not valid sealed data; removing it")
            removeIfUnchanged(key, sealed)
            return null
        }
        return try {
            String(cipher.decrypt(key, bytes), Charsets.UTF_8)
        } catch (e: Exception) {
            if (isPermanent(e)) {
                DebugLog.log("stored value unreadable (${describeException(e)}); removing it")
                cipher.forgetKey()
                removeIfUnchanged(key, sealed)
            } else {
                DebugLog.log("stored value not readable now (${describeException(e)}); keeping it")
            }
            null
        }
    }

    /** Removes [key] only when it still holds [sealed], so a new write is never deleted. */
    private fun removeIfUnchanged(key: String, sealed: String) {
        synchronized(prefs) {
            if (prefs.getString(key, null) == sealed) prefs.edit { remove(key) }
        }
    }

    private fun isPermanent(e: Exception): Boolean =
        e is AEADBadTagException || e is KeyPermanentlyInvalidatedException

    private companion object {
        const val MIGRATED_MARKER = "__migrated"
    }
}
