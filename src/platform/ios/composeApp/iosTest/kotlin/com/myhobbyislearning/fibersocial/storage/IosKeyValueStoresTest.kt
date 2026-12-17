package com.myhobbyislearning.fibersocial.storage

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class NsUserDefaultsKeyValueStoreTest {

    private val store = NsUserDefaultsKeyValueStore("test_store")
    private val other = NsUserDefaultsKeyValueStore("other_store")

    @AfterTest
    fun cleanUp() = runTest {
        for (s in listOf(store, other)) {
            s.remove("k")
            s.remove("k2")
        }
    }

    @Test
    fun missingKeyIsNull() = runTest {
        assertNull(store.getString("k"))
    }

    @Test
    fun putThenGetRoundTrips() = runTest {
        store.putString("k", """{"json":"blob"}""")
        assertEquals("""{"json":"blob"}""", store.getString("k"))
    }

    @Test
    fun putOverwrites() = runTest {
        store.putString("k", "first")
        store.putString("k", "second")
        assertEquals("second", store.getString("k"))
    }

    @Test
    fun removeDeletesAndIsIdempotent() = runTest {
        store.putString("k", "v")
        store.remove("k")
        assertNull(store.getString("k"))
        store.remove("k")
    }

    @Test
    fun storesAreNamespaced() = runTest {
        store.putString("k", "mine")
        assertNull(other.getString("k"))
        other.putString("k", "theirs")
        assertEquals("mine", store.getString("k"))
        assertEquals("theirs", other.getString("k"))
    }
}

/** Counts keychain tests that skipped themselves in this test process. */
internal object KeychainSkips {
    private val skipped = mutableListOf<String>()

    /** Records a skip and returns how many tests have skipped so far. */
    fun record(testName: String): Int {
        skipped += testName
        return skipped.size
    }
}

/**
 * These also run as hosted XCTests (src/platform/ios/FiberSocialTests) where a real
 * keychain daemon exists. The bare simctl-spawned Kotlin/Native test process has none —
 * every write fails with errSecNotAvailable (-25291) — so here the write-path tests
 * skip themselves when the keychain isn't reachable rather than fail on environment.
 */
class KeychainKeyValueStoreTest {

    private val store = KeychainKeyValueStore("test_keychain")
    private val other = KeychainKeyValueStore("other_keychain")

    /**
     * True when this process can write the keychain. When it can't, records the skip: one
     * "SKIPPED (no keychain)" line per test with a running count, so a run's output shows
     * how many keychain tests did not assert anything. The caller must return right after.
     */
    private suspend fun keychainAvailable(testName: String): Boolean {
        store.putString("availability_probe", "x")
        val available = store.getString("availability_probe") != null
        store.remove("availability_probe")
        if (!available) {
            val count = KeychainSkips.record(testName)
            println(
                "FiberSocial: SKIPPED (no keychain) #$count: KeychainKeyValueStoreTest.$testName " +
                    "— no keychain in this test process (errSecNotAvailable); nothing was asserted",
            )
        }
        return available
    }

    @AfterTest
    fun cleanUp() = runTest {
        for (s in listOf(store, other)) {
            s.remove("k")
            s.remove("k2")
        }
    }

    @Test
    fun missingKeyIsNull() = runTest {
        assertNull(store.getString("k"))
    }

    @Test
    fun putThenGetRoundTrips() = runTest {
        if (!keychainAvailable("putThenGetRoundTrips")) return@runTest
        store.putString("k", """{"accessToken":"abc","sessionCookie":"_ravelry_session=x"}""")
        assertEquals(
            """{"accessToken":"abc","sessionCookie":"_ravelry_session=x"}""",
            store.getString("k"),
        )
    }

    @Test
    fun putOverwritesExistingItem() = runTest {
        if (!keychainAvailable("putOverwritesExistingItem")) return@runTest
        // Exercises the SecItemAdd -> errSecDuplicateItem -> SecItemUpdate path.
        store.putString("k", "first")
        store.putString("k", "second")
        assertEquals("second", store.getString("k"))
    }

    @Test
    fun removeDeletesAndIsIdempotent() = runTest {
        if (!keychainAvailable("removeDeletesAndIsIdempotent")) return@runTest
        store.putString("k", "v")
        store.remove("k")
        assertNull(store.getString("k"))
        store.remove("k")
    }

    @Test
    fun servicesAreNamespaced() = runTest {
        if (!keychainAvailable("servicesAreNamespaced")) return@runTest
        store.putString("k", "mine")
        assertNull(other.getString("k"))
        other.putString("k", "theirs")
        assertEquals("mine", store.getString("k"))
        assertEquals("theirs", other.getString("k"))
    }

    @Test
    fun unicodeSurvivesTheUtf8Bridge() = runTest {
        if (!keychainAvailable("unicodeSurvivesTheUtf8Bridge")) return@runTest
        store.putString("k2", "füzzy yårn 🧶")
        assertEquals("füzzy yårn 🧶", store.getString("k2"))
    }
}
