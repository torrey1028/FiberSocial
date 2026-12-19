package com.myhobbyislearning.fibersocial.storage

import android.content.Context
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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
        FakeAndroidKeyStore.keys.remove("fibersocial.kv.$name")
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
        FakeAndroidKeyStore.keys.remove("_androidx_security_master_key_")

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

    @Test
    fun `backup rules exclude the new store file and the old one`() {
        val expected = setOf("${keystoreStoreFileName(AUTH_PREFS_NAME)}.xml", "$AUTH_PREFS_NAME.xml")
        for (res in listOf(R.xml.backup_rules, R.xml.data_extraction_rules)) {
            val excluded = mutableSetOf<String>()
            val parser = context.resources.getXml(res)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "exclude") {
                    excluded += parser.getAttributeValue(null, "path")
                }
            }
            assertTrue(excluded.containsAll(expected), "res $res excludes $excluded")
        }
    }
}
