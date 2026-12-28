package com.myhobbyislearning.fibersocial.login

import com.myhobbyislearning.fibersocial.auth.AuthState
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.auth.TokenHolder
import com.myhobbyislearning.fibersocial.auth.RavelryAuthManager
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.encryptedKeyValueStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import com.myhobbyislearning.fibersocial.testing.NoNetworkRule
import org.junit.Before
import org.junit.Rule
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AuthAndroidViewModelTest {

    private val app = RuntimeEnvironment.getApplication()

    @get:Rule
    val noNetwork = NoNetworkRule()

    @Before
    fun installKeyStore() {
        FakeAndroidKeyStore.install()
        // The process-wide token holder outlives a test while Robolectric resets the stores.
        runBlocking { TokenHolder.process.reset() }
    }

    @Test
    fun `a first launch with no stored token is unauthenticated`() {
        assertEquals(AuthState.Unauthenticated, AuthAndroidViewModel(app).auth.state.value)
    }

    @Test
    fun `a first launch with a stored token is authenticated`() {
        val token = AuthToken(accessToken = "a", refreshToken = "r", expiresAt = Long.MAX_VALUE, sessionCookie = "cookie", requestedScope = RavelryAuthManager.SCOPE)
        runBlocking { KeyValueTokenStorage(encryptedKeyValueStore(app, AUTH_PREFS_NAME)).save(token) }

        assertEquals(AuthState.Authenticated(token), AuthAndroidViewModel(app).auth.state.value)
    }

    @Test
    fun `a stored login from before the message scope asks for one sign in`() {
        val old = AuthToken(accessToken = "a", refreshToken = "r", expiresAt = Long.MAX_VALUE, sessionCookie = "cookie")
        runBlocking { KeyValueTokenStorage(encryptedKeyValueStore(app, AUTH_PREFS_NAME)).save(old) }

        assertEquals(AuthState.ReloginRequired, AuthAndroidViewModel(app).auth.state.value)
    }

    @Test
    fun `the auth url carries the PKCE challenge and a state`() {
        val url = AuthAndroidViewModel(app).buildAuthUrl()

        assertTrue("code_challenge_method=S256" in url, url)
        assertTrue("state=" in url, url)
        assertTrue("redirect_uri=" in url, url)
    }

    @Test
    fun `a redirect whose state does not match is rejected before the code is used`() {
        val viewModel = AuthAndroidViewModel(app)
        viewModel.buildAuthUrl()

        viewModel.handleAuthCode(code = "c", state = "forged", sessionCookie = "cookie")

        val state = assertIs<AuthState.Error>(viewModel.auth.state.value)
        assertEquals("Login could not be verified. Please try again.", state.message)
    }

    @Test
    fun `a redirect with no state is rejected`() {
        val viewModel = AuthAndroidViewModel(app)
        viewModel.buildAuthUrl()

        viewModel.handleAuthCode(code = "c", state = null, sessionCookie = "cookie")

        assertIs<AuthState.Error>(viewModel.auth.state.value)
    }

    @Test
    fun `a redirect that arrives before any auth url was built is rejected`() {
        val viewModel = AuthAndroidViewModel(app)

        viewModel.handleAuthCode(code = "c", state = "anything", sessionCookie = "cookie")

        assertIs<AuthState.Error>(viewModel.auth.state.value)
    }
}
