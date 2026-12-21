package com.myhobbyislearning.fibersocial.storage

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.myhobbyislearning.fibersocial.R
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.security.ProviderException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import javax.crypto.AEADBadTagException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class KeystoreKeyValueStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private var seq = 0
    private lateinit var name: String

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        name = "kv_test_${seq++}_${System.nanoTime()}"
    }

    private fun prefsFile(prefsName: String) = File(context.applicationInfo.dataDir, "shared_prefs/$prefsName.xml")

    private fun createLegacy(values: Map<String, String>) {
        val prefs = EncryptedSharedPreferences.create(
            name,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        val edit = prefs.edit()
        values.forEach { (k, v) -> edit.putString(k, v) }
        check(edit.commit())
    }

    @Test
    fun `fresh install round-trips a value and keeps it out of plain text`() = runTest {
        val store = encryptedKeyValueStore(context, name)
        assertNull(store.getString("token"))
        store.putString("token", "secret-access-token")
        assertEquals("secret-access-token", store.getString("token"))
        // A new instance reads the same file with the same Keystore key.
        assertEquals("secret-access-token", encryptedKeyValueStore(context, name).getString("token"))
        val raw = context.getSharedPreferences(keystoreStoreFileName(name), Context.MODE_PRIVATE)
        assertNotEquals("secret-access-token", raw.getString("token", null))
        assertFalse(prefsFile(keystoreStoreFileName(name)).readText().contains("secret-access-token"))
        // No old file appears on a fresh install.
        assertFalse(prefsFile(name).exists())
    }

    @Test
    fun `remove deletes a value`() = runTest {
        val store = encryptedKeyValueStore(context, name)
        store.putString("token", "v")
        store.remove("token")
        assertNull(store.getString("token"))
    }

    @Test
    fun `an overwrite replaces the value`() = runTest {
        val store = encryptedKeyValueStore(context, name)
        store.putString("token", "one")
        store.putString("token", "two")
        assertEquals("two", store.getString("token"))
    }

    @Test
    fun `a value that cannot be decrypted reads as missing and is removed`() = runTest {
        val store = encryptedKeyValueStore(context, name)
        store.putString("token", "v")
        FakeAndroidKeyStore.loseKey("fibersocial.kv.$name")
        assertNull(store.getString("token"))
        val raw = context.getSharedPreferences(keystoreStoreFileName(name), Context.MODE_PRIVATE)
        assertFalse(raw.contains("token"))
    }

    @Test
    fun `a ciphertext copied to another entry does not decrypt`() = runTest {
        val store = encryptedKeyValueStore(context, name)
        store.putString("a", "value-a")
        val raw = context.getSharedPreferences(keystoreStoreFileName(name), Context.MODE_PRIVATE)
        raw.edit().putString("b", raw.getString("a", null)).commit()
        assertNull(store.getString("b"))
        assertEquals("value-a", store.getString("a"))
    }

    @Test
    fun `an upgrade moves the old encrypted values and deletes the old file`() = runTest {
        createLegacy(mapOf("token" to "old-token", "other" to "old-other"))
        assertTrue(prefsFile(name).exists())

        val store = encryptedKeyValueStore(context, name)

        assertEquals("old-token", store.getString("token"))
        assertEquals("old-other", store.getString("other"))
        assertFalse(prefsFile(name).exists())
        assertFalse(FakeAndroidKeyStore.keys.containsKey("_androidx_security_master_key_"))
        // A second start finds nothing to migrate and keeps the values.
        assertEquals("old-token", encryptedKeyValueStore(context, name).getString("token"))
    }

    @Test
    fun `an upgrade keeps a value that is already in the new store`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        val first = encryptedKeyValueStore(context, name)
        first.putString("token", "newer-token")
        createLegacy(mapOf("token" to "stale-token")) // a crash left the old file behind
        assertEquals("newer-token", encryptedKeyValueStore(context, name).getString("token"))
        assertFalse(prefsFile(name).exists())
    }

    @Test
    fun `a corrupt old file is wiped and the user signs in again`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        // The master key is gone, so the Tink keyset in the old file cannot be opened.
        FakeAndroidKeyStore.loseKey("_androidx_security_master_key_")

        val store = encryptedKeyValueStore(context, name)

        assertNull(store.getString("token"))
        assertFalse(prefsFile(name).exists())
        store.putString("token", "fresh")
        assertEquals("fresh", store.getString("token"))
    }

    @Test
    fun `an old file that is not valid prefs is wiped`() = runTest {
        val file = prefsFile(name)
        file.parentFile!!.mkdirs()
        file.writeText("not xml at all")

        val store = encryptedKeyValueStore(context, name)

        assertNull(store.getString("token"))
        assertFalse(file.exists())
    }

    /** Excluded paths per section: `full-backup-content`, `cloud-backup`, `device-transfer`. */
    private fun excludesBySection(res: Int): Map<String, Set<String>> {
        val result = mutableMapOf<String, MutableSet<String>>()
        val parser = context.resources.getXml(res)
        var section: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "full-backup-content", "cloud-backup", "device-transfer" -> {
                    section = parser.name
                    result.getOrPut(parser.name) { mutableSetOf() }
                }
                "exclude" -> result.getOrPut(checkNotNull(section)) { mutableSetOf() } +=
                    parser.getAttributeValue(null, "path")
            }
        }
        return result
    }

    private val expectedExcludes
        get() = setOf("${keystoreStoreFileName(AUTH_PREFS_NAME)}.xml", "$AUTH_PREFS_NAME.xml")

    @Test
    fun `backup rules exclude the new store file and the old one`() {
        val sections = excludesBySection(R.xml.backup_rules)
        assertEquals(setOf("full-backup-content"), sections.keys)
        assertTrue(sections.getValue("full-backup-content").containsAll(expectedExcludes), "excludes $sections")
    }

    @Test
    fun `cloud backup excludes the new store file and the old one`() {
        val excluded = excludesBySection(R.xml.data_extraction_rules)["cloud-backup"]
        assertNotNull(excluded, "no cloud-backup section")
        assertTrue(excluded.containsAll(expectedExcludes), "cloud-backup excludes $excluded")
    }

    @Test
    fun `device transfer excludes the new store file and the old one`() {
        val excluded = excludesBySection(R.xml.data_extraction_rules)["device-transfer"]
        assertNotNull(excluded, "no device-transfer section")
        assertTrue(excluded.containsAll(expectedExcludes), "device-transfer excludes $excluded")
    }

    // --- failure handling ---

    private fun newPrefs(delegateTo: SharedPreferences = context.getSharedPreferences(
        keystoreStoreFileName(name), Context.MODE_PRIVATE,
    )) = delegateTo

    private val alias get() = "fibersocial.kv.$name"

    private fun plainStore(cipher: KeystoreCipher = KeystoreCipher(alias), prefs: SharedPreferences = newPrefs()) =
        KeystoreKeyValueStore(prefs, cipher)

    @Test
    fun `a transient keystore failure keeps the stored value`() = runTest {
        val good = plainStore()
        good.putString("token", "v")
        val flaky = plainStore(object : KeystoreCipher(alias) {
            override fun decrypt(entryKey: String, sealed: ByteArray): ByteArray =
                throw ProviderException("keystore busy")
        })

        assertNull(flaky.getString("token"))

        assertEquals("v", good.getString("token"))
    }

    @Test
    fun `a bad Base64 value reads as missing and is removed`() = runTest {
        val store = plainStore()
        newPrefs().edit().putString("token", "%%% not base64 %%%").commit()
        assertNull(store.getString("token"))
        assertFalse(newPrefs().contains("token"))
    }

    @Test
    fun `a value that is too short reads as missing and is removed`() = runTest {
        val store = plainStore()
        // Valid Base64 of 12 bytes: only the IV, no ciphertext or tag.
        newPrefs().edit().putString("token", "AAAAAAAAAAAAAAAA").commit()
        assertNull(store.getString("token"))
        assertFalse(newPrefs().contains("token"))
    }

    @Test
    fun `a value shorter than the IV plus the tag is removed before the keystore is asked`() = runTest {
        var asked = false
        val store = plainStore(object : KeystoreCipher(alias) {
            override fun decrypt(entryKey: String, sealed: ByteArray): ByteArray {
                asked = true
                throw ProviderException("keystore busy")
            }
        })
        // Valid Base64 of 20 bytes: longer than the 12 byte IV, shorter than IV plus 16 byte tag.
        newPrefs().edit().putString("token", "AAAAAAAAAAAAAAAAAAAAAAAAAAA=").commit()
        assertNull(store.getString("token"))
        assertFalse(asked)
        assertFalse(newPrefs().contains("token"))
    }

    @Test
    fun `an IllegalArgumentException from the keystore keeps the stored value`() = runTest {
        val good = plainStore()
        good.putString("token", "v")
        val flaky = plainStore(object : KeystoreCipher(alias) {
            override fun decrypt(entryKey: String, sealed: ByteArray): ByteArray =
                throw IllegalArgumentException("keystore rejected the parameters")
        })

        assertNull(flaky.getString("token"))

        assertEquals("v", good.getString("token"))
    }

    @Test
    fun `a key that is permanently invalidated removes the value`() = runTest {
        val good = plainStore()
        good.putString("token", "v")
        val invalid = plainStore(object : KeystoreCipher(alias) {
            override fun decrypt(entryKey: String, sealed: ByteArray): ByteArray =
                throw KeyPermanentlyInvalidatedException()
        })
        assertNull(invalid.getString("token"))
        assertFalse(newPrefs().contains("token"))
    }

    @Test
    fun `a new write that lands during a failed read is not deleted`() = runTest {
        val writer = plainStore()
        writer.putString("token", "old")
        val racing = plainStore(object : KeystoreCipher(alias) {
            override fun decrypt(entryKey: String, sealed: ByteArray): ByteArray {
                // A second store writes a new login while this read is failing.
                writer.writeString("token", "new-login", synchronous = true)
                throw AEADBadTagException("bad tag")
            }
        })

        assertNull(racing.getString("token"))

        assertEquals("new-login", writer.getString("token"))
    }

    @Test
    fun `stores with the same alias create the key once`() {
        val ciphers = List(8) { KeystoreCipher(alias) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(ciphers.size)
        try {
            val sealed = ciphers.map { c ->
                pool.submit<ByteArray> {
                    start.await()
                    c.encrypt("k", "v".toByteArray())
                }
            }
            start.countDown()
            val all = sealed.map { it.get() }
            assertEquals(1, FakeAndroidKeyStore.generated[alias])
            all.forEach { assertEquals("v", String(ciphers[0].decrypt("k", it))) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `a failing keystore during the migration keeps the old file and does not throw`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        val broken = plainStore(object : KeystoreCipher(alias) {
            override fun encrypt(entryKey: String, plain: ByteArray): ByteArray =
                throw ProviderException("keystore broken")
        })

        migrateLegacyEncryptedPrefs(context, name, broken)

        assertTrue(prefsFile(name).exists())
        assertFalse(broken.isMigrated())
        // A later start with a working Keystore finishes the move.
        assertEquals("old-token", encryptedKeyValueStore(context, name).getString("token"))
        assertFalse(prefsFile(name).exists())
    }

    @Test
    fun `a failed commit keeps the old file`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        val store = plainStore(prefs = FailingCommitPrefs(newPrefs()))

        migrateLegacyEncryptedPrefs(context, name, store)

        assertTrue(prefsFile(name).exists())
        assertEquals("old-token", encryptedKeyValueStore(context, name).getString("token"))
        assertFalse(prefsFile(name).exists())
    }

    @Test
    fun `a failed marker commit keeps the old file`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        val store = plainStore(prefs = MarkerCommitFailsPrefs(newPrefs()))

        migrateLegacyEncryptedPrefs(context, name, store)

        assertTrue(prefsFile(name).exists())
        assertFalse(store.isMigrated())
        // The value was copied, and a later start with a working store finishes the move.
        assertEquals("old-token", encryptedKeyValueStore(context, name).getString("token"))
        assertFalse(prefsFile(name).exists())
    }

    @Test
    fun `an old file that only has its xml bak backup is still migrated`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        // A crash during a save can leave only the backup, which Android restores on the next open.
        val backup = File(prefsFile(name).path + ".bak")
        check(prefsFile(name).renameTo(backup))

        val store = encryptedKeyValueStore(context, name)

        assertEquals("old-token", store.getString("token"))
        assertFalse(prefsFile(name).exists())
        assertFalse(backup.exists())
    }

    @Test
    fun `a failed delete of the old file does not bring tokens back after sign-out`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        val stuck = object : ContextWrapper(context) {
            override fun deleteSharedPreferences(name: String): Boolean = false
        }
        val store = plainStore()

        migrateLegacyEncryptedPrefs(stuck, name, store)
        assertEquals("old-token", store.getString("token"))
        assertTrue(prefsFile(name).exists())

        store.remove("token") // sign out
        val restarted = encryptedKeyValueStore(context, name)

        assertNull(restarted.getString("token"))
        assertFalse(prefsFile(name).exists())
    }

    @Test
    fun `a failed delete of the old master key is ignored`() = runTest {
        createLegacy(mapOf("token" to "old-token"))
        FakeAndroidKeyStore.failDeletes = true
        try {
            val store = encryptedKeyValueStore(context, name)
            assertEquals("old-token", store.getString("token"))
            assertFalse(prefsFile(name).exists())
        } finally {
            FakeAndroidKeyStore.failDeletes = false
        }
    }
}

/** A [SharedPreferences] whose `putBoolean` edits (the migration marker) never commit. */
private class MarkerCommitFailsPrefs(private val delegate: SharedPreferences) : SharedPreferences by delegate {
    override fun edit(): SharedPreferences.Editor = MarkerEditor(delegate.edit())

    private class MarkerEditor(private val d: SharedPreferences.Editor) : SharedPreferences.Editor by d {
        private var markerWritten = false
        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { d.putString(key, value) }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor =
            apply { markerWritten = true }
        override fun commit(): Boolean = if (markerWritten) false else d.commit()
    }
}

/** A [SharedPreferences] whose `putString` edits never commit successfully. */
private class FailingCommitPrefs(private val delegate: SharedPreferences) : SharedPreferences by delegate {
    override fun edit(): SharedPreferences.Editor = FailingEditor(delegate.edit())

    private class FailingEditor(private val d: SharedPreferences.Editor) : SharedPreferences.Editor by d {
        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { d.putString(key, value) }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor =
            apply { d.putBoolean(key, value) }
        override fun commit(): Boolean = false
    }
}
