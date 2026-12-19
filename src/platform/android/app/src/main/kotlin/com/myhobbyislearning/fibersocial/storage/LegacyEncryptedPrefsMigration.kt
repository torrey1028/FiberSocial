package com.myhobbyislearning.fibersocial.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.debug.describeException
import java.io.File
import java.security.KeyStore

/*
 * REMOVE AFTER ONE RELEASE. This file is the only user of `androidx.security:security-crypto`
 * (deprecated). It stays for one release so an upgrading user keeps the sign-in. When it is
 * gone, delete this file, its test, and the dependency line in app/build.gradle.kts.
 */

private val migrationLock = Any()

/**
 * Moves the values of the old `EncryptedSharedPreferences` file [legacyName] into [target],
 * once. Returns at once when the old file does not exist (a fresh install, or already migrated).
 *
 * Order: copy every value, commit, and only then delete the old file and its master key. If
 * the process dies in between, the next call copies again and nothing is lost.
 *
 * If the old file cannot be read (a corrupt keyset), the old file is deleted and nothing is
 * copied: the user signs in again, as before. If a value cannot be written, the old file stays,
 * and the next call tries again.
 */
internal fun migrateLegacyEncryptedPrefs(
    appContext: Context,
    legacyName: String,
    target: KeystoreKeyValueStore,
    openLegacy: (Context, String) -> SharedPreferences = ::openLegacyEncryptedPrefs,
) = synchronized(migrationLock) {
    if (!legacyFile(appContext, legacyName).exists()) return@synchronized
    val values = try {
        openLegacy(appContext, legacyName).all.filterValues { it is String }
    } catch (e: Exception) {
        DebugLog.log("old encrypted prefs unreadable (${describeException(e)}); wiping, user signs in again")
        deleteLegacy(appContext, legacyName)
        return@synchronized
    }
    for ((key, value) in values) {
        if (target.contains(key)) continue
        if (!target.writeString(key, value as String, synchronous = true)) {
            DebugLog.log("could not write a migrated value; keeping the old file for the next start")
            return@synchronized
        }
    }
    deleteLegacy(appContext, legacyName)
}

private fun legacyFile(appContext: Context, name: String) =
    File(appContext.applicationInfo.dataDir, "shared_prefs/$name.xml")

private fun openLegacyEncryptedPrefs(appContext: Context, name: String): SharedPreferences =
    EncryptedSharedPreferences.create(
        name,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        appContext,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

/** The Tink keysets live inside the old prefs file, so deleting it removes them too. */
private fun deleteLegacy(appContext: Context, name: String) {
    appContext.deleteSharedPreferences(name)
    try {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(LEGACY_MASTER_KEY_ALIAS)
    } catch (e: Exception) {
        DebugLog.log("could not delete the old master key (${describeException(e)})")
    }
}

/** Alias `MasterKeys.AES256_GCM_SPEC` uses. */
private const val LEGACY_MASTER_KEY_ALIAS = "_androidx_security_master_key_"
