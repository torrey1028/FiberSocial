package com.myhobbyislearning.fibersocial.testing

import android.security.keystore.KeyGenParameterSpec
import com.myhobbyislearning.fibersocial.auth.TokenHolder
import kotlinx.coroutines.runBlocking
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * An in-memory `AndroidKeyStore` for Robolectric, which has none. It lets the real
 * `KeystoreCipher` and the old `EncryptedSharedPreferences` (for the migration test) run in
 * a unit test, so the code under test keeps its production path (`encryptedKeyValueStore`)
 * instead of a test seam.
 *
 * Cipher key caches are process-wide too, so use [loseKey] (not `keys.remove`) to drop a key.
 *
 * Keys live in one process-wide map, like the real key store lives outside any one app run.
 * The provider is also process-wide: [install] adds it to `java.security.Security` once and
 * it stays for the rest of the test JVM, so call it from every test class that reaches an
 * encrypted store, whatever order the classes run in.
 */
object FakeAndroidKeyStore {
    private const val NAME = "AndroidKeyStore"
    internal val keys = ConcurrentHashMap<String, SecretKey>()

    /** How many keys the fake generated per alias. */
    internal val generated = ConcurrentHashMap<String, Int>()

    /** While true, deleting an entry throws, like a Keystore that is busy. */
    @Volatile
    internal var failDeletes = false

    /** Removes a key and drops the cipher's cached copy, like a key lost on a real device. */
    internal fun loseKey(alias: String) {
        keys.remove(alias)
        com.myhobbyislearning.fibersocial.storage.KeystoreCipher.forgetAllKeys()
    }

    @Synchronized
    fun install() {
        if (Security.getProvider(NAME) == null) Security.addProvider(FakeProvider())
        // The process-wide token holder outlives a test while Robolectric resets the stores, so
        // every suite starts without a token another suite left behind.
        runBlocking { TokenHolder.process.reset() }
    }

    private class FakeProvider : Provider(NAME, 1.0, "In-memory AndroidKeyStore for unit tests") {
        init {
            putService(object : Service(this, "KeyStore", NAME, FakeKeyStoreSpi::class.java.name, null, null) {
                override fun newInstance(constructorParameter: Any?): Any = FakeKeyStoreSpi()
            })
            putService(object : Service(this, "KeyGenerator", "AES", FakeKeyGeneratorSpi::class.java.name, null, null) {
                override fun newInstance(constructorParameter: Any?): Any = FakeKeyGeneratorSpi()
            })
        }
    }

    private class FakeKeyGeneratorSpi : KeyGeneratorSpi() {
        private var alias: String? = null

        override fun engineInit(random: SecureRandom?) = error("needs a KeyGenParameterSpec")

        override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) {
            alias = (params as KeyGenParameterSpec).keystoreAlias
        }

        override fun engineInit(keysize: Int, random: SecureRandom?) = error("needs a KeyGenParameterSpec")

        override fun engineGenerateKey(): SecretKey {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return SecretKeySpec(bytes, "AES").also {
                keys[checkNotNull(alias)] = it
                generated.merge(alias!!, 1, Int::plus)
            }
        }
    }

    private class FakeKeyStoreSpi : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? = keys[alias]
        override fun engineContainsAlias(alias: String): Boolean = keys.containsKey(alias)
        override fun engineIsKeyEntry(alias: String): Boolean = keys.containsKey(alias)
        override fun engineIsCertificateEntry(alias: String): Boolean = false
        override fun engineAliases() = Collections.enumeration(keys.keys.toList())
        override fun engineSize(): Int = keys.size
        override fun engineDeleteEntry(alias: String) {
            if (failDeletes) throw java.security.KeyStoreException("delete failed (test)")
            keys.remove(alias)
        }
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<out Certificate>?) {
            keys[alias] = key as SecretKey
        }
        override fun engineSetKeyEntry(alias: String, key: ByteArray?, chain: Array<out Certificate>?) =
            error("unsupported")
        override fun engineSetCertificateEntry(alias: String, cert: Certificate?) = error("unsupported")
        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String): Certificate? = null
        override fun engineGetCertificateAlias(cert: Certificate?): String? = null
        override fun engineGetCreationDate(alias: String): Date? = if (keys.containsKey(alias)) Date() else null
        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
    }
}
