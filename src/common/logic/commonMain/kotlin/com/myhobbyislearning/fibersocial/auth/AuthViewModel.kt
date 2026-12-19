package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.debug.describeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Represents the authentication lifecycle state emitted by [AuthViewModel].
 */
sealed class AuthState {
    /** No credentials are stored; the user must log in. */
    object Unauthenticated : AuthState()

    /** A login or token-check operation is in progress. */
    object Loading : AuthState()

    /**
     * A stored login was made before the message scope existed (issue #392). It is NOT
     * published as [Authenticated]: the host signs the user out once (token, cookies and
     * sync only: the settings stay), then calls [AuthViewModel.noticeReloginForMessages].
     */
    object ReloginRequired : AuthState()

    /**
     * The user is authenticated and [token] is ready for use.
     * @property token The current valid credentials.
     */
    data class Authenticated(val token: AuthToken) : AuthState()

    /**
     * An error occurred during login or token loading.
     * @property message Human-readable description of the failure.
     * @property isNotice True when [message] is an expected notice, not a failure: the login
     * screen shows it in a neutral style.
     */
    data class Error(val message: String, val isNotice: Boolean = false) : AuthState()
}

/**
 * Platform-agnostic ViewModel that drives the authentication UI state.
 *
 * Exposes a [state] flow that platform ViewModels (e.g. `AuthAndroidViewModel`) collect
 * and forward to Compose.
 *
 * @param repository Auth business logic and token persistence.
 * @param scope Coroutine scope tied to the ViewModel's lifecycle.
 */
class AuthViewModel(
    private val repository: AuthRepository,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<AuthState>(AuthState.Unauthenticated)

    /** Observable auth state. Starts as [AuthState.Unauthenticated]. */
    val state: StateFlow<AuthState> = _state.asStateFlow()

    /**
     * Completes the OAuth flow after the WebView captures the redirect.
     *
     * @param authCode One-time code from the OAuth redirect.
     * @param codeVerifier PKCE verifier generated before the auth URL was built.
     * @param redirectUri Must match the URI used in the original auth request.
     * @param sessionCookie `www.ravelry.com` cookie string captured by the WebView,
     *   stored for later use in HTML scraping.
     */
    fun onAuthCodeReceived(
        authCode: String,
        codeVerifier: String,
        redirectUri: String,
        sessionCookie: String? = null,
    ) {
        scope.launch {
            _state.value = AuthState.Loading
            _state.value = try {
                AuthState.Authenticated(
                    repository.login(authCode, codeVerifier, redirectUri, sessionCookie)
                )
            } catch (e: CancellationException) {
                // Backing out of login mid-exchange is not a failure — don't buffer a
                // line that reads like one, and let cancellation propagate normally.
                throw e
            } catch (e: Exception) {
                // The screen shows only fixed copy; the class + cause chain are what
                // distinguish a network drop from a server rejection, so log them.
                DebugLog.log("Login token exchange failed: ${describeException(e)}")
                AuthState.Error(LOGIN_FAILED_MESSAGE)
            }
        }
    }

    /**
     * Checks for a persisted token on app launch.
     *
     * Transitions to [AuthState.Authenticated] if a token is found,
     * or [AuthState.Unauthenticated] if none exists or loading fails.
     */
    fun checkStoredAuth() {
        scope.launch {
            _state.value = AuthState.Loading
            _state.value = try {
                val token = repository.getStoredToken()
                when {
                    token == null -> AuthState.Unauthenticated
                    // One-time: the sign-out clears this token, and every later login records
                    // its scope, so no later launch or update gets here again.
                    token.predatesMessageScope -> AuthState.ReloginRequired
                    else -> AuthState.Authenticated(token)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Without this line a corrupted token store produces an endless
                // "login doesn't stick" loop with zero evidence in the exported log.
                DebugLog.log("Stored-auth check failed: ${describeException(e)}")
                AuthState.Unauthenticated
            }
        }
    }

    /**
     * Surfaces a login failure detected before the token exchange (e.g. the OAuth redirect's
     * `state` failed validation, issue #149) as an [AuthState.Error] so the login screen can
     * show [message] and offer a retry, rather than silently dropping the user back.
     */
    fun failLogin(message: String) {
        _state.value = AuthState.Error(message)
    }

    /**
     * Shows [RELOGIN_FOR_MESSAGES_MESSAGE] on the login screen as a notice, after the forced
     * sign-out of issue #392. Like [logout], it clears [DebugLog]: the buffer holds the
     * outgoing session's lines.
     */
    fun noticeReloginForMessages() {
        DebugLog.clear()
        _state.value = AuthState.Error(RELOGIN_FOR_MESSAGES_MESSAGE, isNotice = true)
    }

    /** Clears stored credentials and returns to [AuthState.Unauthenticated]. */
    fun logout() {
        scope.launch {
            repository.logout()
            // The buffer holds the outgoing user's login trace (URLs, timestamps,
            // possibly an opted-in cookie value); the next account on this process
            // must not be able to export it.
            DebugLog.clear()
            _state.value = AuthState.Unauthenticated
        }
    }
}

/**
 * Fixed copy for a failed token exchange. The exception text can carry library or response
 * detail, so the screen never shows it; the detail goes to [DebugLog] instead.
 */
const val LOGIN_FAILED_MESSAGE: String = "Sign-in failed. Please try again."

/**
 * Shown on the login screen after the one-time sign-out for the message scope (issue #392).
 * Owner decision: force a re-login on this upgrade only, and keep the user settings.
 */
const val RELOGIN_FOR_MESSAGES_MESSAGE: String = "Please sign in again to turn on Messages."
