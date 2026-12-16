package com.myhobbyislearning.fibersocial.feed

import android.app.Application
import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.auth.AccountScopedStore
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.storage.BLOCKED_USERS_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.jar.JarFile
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Guards for the lists that decide what a session reset touches. A new view model or a new
 * account store that is not in a list would keep the data of the old account silently.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SessionWiringTest {

    private val app: Application = RuntimeEnvironment.getApplication()

    @Test
    fun `every SessionScoped view model of the screen model is in the reset list`() {
        // Every getter of FeedScreenModel that returns a SessionScoped class.
        val getters: List<Method> = FeedScreenModel::class.java.methods
            .filter { SessionScoped::class.java.isAssignableFrom(it.returnType) }
        assertTrue(getters.size >= 16, "the screen model has ${getters.size} session-scoped view models")

        // A screen model whose getters return a distinct instance each, made without a constructor.
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe")
            .apply { isAccessible = true }.get(null)
        val allocate = unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
        val instances = getters.associateWith { allocate.invoke(unsafe, it.returnType) as SessionScoped }
        val model = Proxy.newProxyInstance(
            FeedScreenModel::class.java.classLoader,
            arrayOf(FeedScreenModel::class.java),
        ) { _, method, _ -> instances[method] ?: error("unexpected call of ${method.name}") } as FeedScreenModel

        val listed = model.sessionScopedViewModels()

        assertEquals(
            instances.values.toSet(),
            listed.toSet(),
            "view models missing from sessionScopedViewModels(): " +
                getters.filter { instances.getValue(it) !in listed }.map { it.name },
        )
        assertEquals(listed.size, listed.toSet().size, "a view model is listed twice")
    }

    @Test
    fun `every account store class is in the Android account store lists`() {
        val blockedUsers = KeyValueBlockedUsersStore(plainKeyValueStore(app, BLOCKED_USERS_PREFS_NAME))
        val wired = (androidAccountStores(app) + androidAccountScopedStores(blockedUsers)).map { it.javaClass.name }.toSet()
        val existing = concreteClassesOf(AccountDataStore::class.java, AccountScopedStore::class.java)

        assertEquals(existing, wired, "store classes that are not in androidAccountStores/androidAccountScopedStores")
    }

    /** The directory or the jar that holds [clazz]. */
    private fun classRoot(clazz: Class<*>): File {
        val resource = clazz.name.replace('.', '/') + ".class"
        val url = checkNotNull(clazz.classLoader.getResource(resource)) { "no resource for ${clazz.name}" }
        return if (url.protocol == "jar") {
            File(java.net.URI(url.path.substringBefore("!")))
        } else {
            File(url.toURI().path.removeSuffix(resource))
        }
    }

    /** The concrete classes of this app and of the common module that implement one of [types]. */
    private fun concreteClassesOf(vararg types: Class<*>): Set<String> {
        val roots = listOf(FeedAndroidViewModel::class.java, AccountDataStore::class.java)
            .map { classRoot(it) }
        val names = mutableListOf<String>()
        for (root in roots) {
            if (root.isDirectory) {
                root.walkTopDown().filter { it.extension == "class" }
                    .forEach { names += it.relativeTo(root).path.removeSuffix(".class").replace(File.separatorChar, '.') }
            } else {
                JarFile(root).use { jar ->
                    jar.entries().asSequence().filter { it.name.endsWith(".class") }
                        .forEach { names += it.name.removeSuffix(".class").replace('/', '.') }
                }
            }
        }
        return names.filter { it.startsWith("com.myhobbyislearning.fibersocial") }
            .mapNotNull { runCatching { Class.forName(it, false, javaClass.classLoader) }.getOrNull() }
            .filter { c ->
                types.any { it.isAssignableFrom(c) } && !c.isInterface &&
                    !Modifier.isAbstract(c.modifiers) && !c.isAnonymousClass && c.simpleName.isNotEmpty()
            }
            .map { it.name }
            .toSet()
    }
}
