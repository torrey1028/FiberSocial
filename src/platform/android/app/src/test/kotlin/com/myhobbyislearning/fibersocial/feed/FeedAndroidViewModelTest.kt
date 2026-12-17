package com.myhobbyislearning.fibersocial.feed

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.isActive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import org.junit.Before
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Smoke test of the manual DI assembly in [FeedAndroidViewModel]: no request is sent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FeedAndroidViewModelTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun installKeyStore() = FakeAndroidKeyStore.install()
    private val store = ViewModelStore()

    private fun create(): FeedAndroidViewModel =
        ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[FeedAndroidViewModel::class.java]

    @Test
    fun `every part of the shared models is wired`() {
        val viewModel = create()
        val models = viewModel.models

        assertNotNull(models.feed)
        assertNotNull(models.stores)
        assertNotNull(models.blockedUsersStore)
    }

    @Test
    fun `the view model delegates its screen model to the shared models`() {
        val viewModel = create()

        assertSame(viewModel.models.feed, viewModel.feed)
        assertSame(viewModel.models.persistenceScope, viewModel.persistenceScope)
    }

    @Test
    fun `the persistence scope is alive while the view model is kept and cancelled when it is cleared`() {
        val viewModel = create()
        val scope = viewModel.persistenceScope

        assertTrue(scope.isActive)
        store.clear()
        assertTrue(!scope.isActive)
    }

    @Test
    fun `the same store returns the same view model`() {
        assertSame(create(), create())
    }
}
