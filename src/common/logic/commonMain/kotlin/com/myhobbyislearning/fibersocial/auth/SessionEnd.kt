package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.debug.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The two ways a session ends: the user logs out, or the session expires. Both run the same
 * [SessionResetter.resetSession], so neither one can leave data of the account behind.
 *
 * The reset runs in [scope] (the scope of the app model, not of a screen), because the screen
 * leaves the composition as soon as the auth state changes.
 */
class SessionEnd(
    private val resetter: SessionResetter,
    private val scope: CoroutineScope,
) {
    private var running = false

    /**
     * Resets the session, then calls [afterReset]. [afterReset] also runs when a step
     * failed: the user must be able to log out. It changes the UI state.
     *
     * A call while a reset is running is ignored: a request that fails because of the reset
     * itself must not start a second one. Call it on the main thread.
     */
    fun end(afterReset: () -> Unit) {
        launchReset(afterReset) { resetter.resetSession() }
    }

    /**
     * The one-time forced sign-out (issue #392): [SessionResetter.signOutKeepingSettings],
     * then [afterReset]. Returns false when a reset is already running: nothing was started
     * and [afterReset] will NOT run, so the caller must leave its waiting screen itself. The reset that is running may
     * then end with its own [afterReset], which can replace what the caller showed.
     */
    fun endKeepingSettings(afterReset: () -> Unit): Boolean =
        launchReset(afterReset) { resetter.signOutKeepingSettings() }

    private fun launchReset(afterReset: () -> Unit, reset: suspend () -> Unit): Boolean {
        if (running) return false
        running = true
        scope.launch {
            try {
                reset()
            } catch (e: Exception) {
                AppLog.error("ending the session failed", e)
            } finally {
                running = false
                afterReset()
            }
        }
        return true
    }

    /** The user chose to log out. [logout] changes the auth state. */
    fun onExplicitLogout(logout: () -> Unit) = end(logout)

    /** The session expired. [showLogin] opens the login screen. [logout] changes the auth state. */
    fun onSessionExpired(showLogin: () -> Unit, logout: () -> Unit) = end {
        showLogin()
        logout()
    }
}
