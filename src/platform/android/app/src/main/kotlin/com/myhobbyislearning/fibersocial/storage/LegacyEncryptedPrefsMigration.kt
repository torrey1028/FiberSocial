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
 * It never throws.
 *
 * Order: copy every value, commit, write the `__migrated` marker, and only then delete the old
 * file and its master key. If the process dies before the marker, the next call copies again
 * and nothing is lost. With the marker, the next call never copies: it only tries the delete
 * again, so a sign-out after a failed delete stays a sign-out.
 *
 * If the old file cannot be read (a corrupt keyset), it is deleted and nothing is copied: the
 * user signs in again. If a value cannot be written, the old file stays, and the next call
 * tries again.
 */
internal fun migrateLegacyEncryptedPrefs(
    appContext: Context,
    legacyName: String,
    target: KeystoreKeyValueStore,
    openLegacy: (Context, String) -> SharedPreferences = ::openLegacyEncryptedPrefs,
) = synchronized(migrationLock) {
    if (!legacyFilesExist(appContext, legacyName)) return@synchronized
    if (target.isMigrated()) {
        deleteLegacy(appContext, legacyName)
        return@synchronized
    }
    val values = try {
        openLegacy(appContext, legacyName).all.filterValues { it is String }
    } catch (e: Exception) {
        DebugLog.log("old encrypted prefs unreadable (${describeException(e)}); wiping, user signs in again")
        deleteLegacy(appContext, legacyName)
        return@synchronized
    }
    try {
        for ((key, value) in values) {
            if (target.contains(key)) continue
            if (!target.writeString(key, value as String, synchronous = true)) {
                DebugLog.log("could not write a migrated value; keeping the old file for the next start")
                return@synchronized
            }
        }
        if (!target.markMigrated()) {
            DebugLog.log("could not write the migration marker; keeping the old file for the next start")
            return@synchronized
        }
    } catch (e: Exception) {
        DebugLog.log("migration write failed (${describeException(e)}); keeping the old file, user signs in again")
        return@synchronized
    }
    deleteLegacy(appContext, legacyName)
}

/**
 * True when the old file or its `.xml.bak` backup exists. Android writes the backup while it
 * saves, and a crash can leave only the backup, which Android restores on the next open.
 * [Context.deleteSharedPreferences] removes both files.
 */
private fun legacyFilesExist(appContext: Context, name: String): Boolean {
    val dir = File(appContext.applicationInfo.dataDir, "shared_prefs")
    return File(dir, "$name.xml").exists() || File(dir, "$name.xml.bak").exists()
}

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
    if (!appContext.deleteSharedPreferences(name)) {
        DebugLog.log("could not delete the old prefs file; it is tried again on the next start")
    }
    try {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(LEGACY_MASTER_KEY_ALIAS)
    } catch (e: Exception) {
        DebugLog.log("could not delete the old master key (${describeException(e)})")
    }
}

/** Alias `MasterKeys.AES256_GCM_SPEC` uses. */
private const val LEGACY_MASTER_KEY_ALIAS = "_androidx_security_master_key_"
