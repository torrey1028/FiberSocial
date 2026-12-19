package com.myhobbyislearning.fibersocial.storage

import android.content.Context
import android.content.SharedPreferences

/** [KeyValueStore] over a [SharedPreferences] instance, plain or encrypted alike. */
class SharedPreferencesKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
    override suspend fun getString(key: String): String? = prefs.getString(key, null)

    override suspend fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override suspend fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

/** `SharedPreferences` file names, centralized so every call site agrees on them. */
const val AUTH_PREFS_NAME = "fibersocial_auth"
const val NOTIFICATION_STATE_PREFS_NAME = StoreNames.NOTIFICATION_STATE
const val NOTIFICATION_SETTINGS_PREFS_NAME = StoreNames.NOTIFICATION_SETTINGS
const val BLOCKED_USERS_PREFS_NAME = StoreNames.BLOCKED_USERS

/**
 * Plain `SharedPreferences`-backed store — for non-sensitive data.
 *
 * Uses [Context.getApplicationContext] regardless of what [context] is, so a store built
 * from (and potentially `remember`-cached alongside) an Activity context never retains a
 * reference to it — matching [encryptedKeyValueStore]'s existing convention.
 */
fun plainKeyValueStore(context: Context, name: String): KeyValueStore =
    SharedPreferencesKeyValueStore(context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE))

/**
 * Keystore-backed store — for secrets like OAuth tokens.
 *
 * Each value is encrypted with an AES-GCM key held in the `AndroidKeyStore` (non-exportable,
 * see [KeystoreCipher]) and kept in a plain `SharedPreferences` file named
 * [keystoreStoreFileName]. The first call after an upgrade also moves any values from the old
 * `EncryptedSharedPreferences` file into the new one (see [migrateLegacyEncryptedPrefs]).
 *
 * An entry that cannot be decrypted (the key is gone, for example after a restore on another
 * device) reads as missing and is removed, so the user signs in again instead of the app failing.
 */
fun encryptedKeyValueStore(context: Context, name: String): KeyValueStore {
    val appContext = context.applicationContext
    val store = KeystoreKeyValueStore(
        prefs = appContext.getSharedPreferences(keystoreStoreFileName(name), Context.MODE_PRIVATE),
        cipher = KeystoreCipher(keyAlias = "fibersocial.kv.$name"),
    )
    migrateLegacyEncryptedPrefs(appContext, legacyName = name, target = store)
    return store
}

/**
 * The `SharedPreferences` file (without `.xml`) that holds the encrypted values of the store
 * [name]. `backup_rules.xml` and `data_extraction_rules.xml` must exclude this file.
 */
fun keystoreStoreFileName(name: String): String = "${name}_ks"
