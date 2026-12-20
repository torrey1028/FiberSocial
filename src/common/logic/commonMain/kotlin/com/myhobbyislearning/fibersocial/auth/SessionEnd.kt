package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.debug.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The ways a session ends: the user signs out, the user signs out and erases the settings of
 * the account, the session expires, or the app forces one sign-out (issue #392). Each runs
 * the same [SessionResetter] steps. Only "sign out and erase" deletes settings.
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
     * Signs out ([SessionResetter.signOut]: the settings stay), then calls [afterReset].
     * [afterReset] also runs when a step failed: the user must be able to log out. It changes
     * the UI state. Returns false when a reset is already running: nothing was started and
     * [afterReset] will NOT run, so a caller that waits on it must leave its waiting screen
     * itself. The reset that is running may then end with its own [afterReset].
     *
     * A call while a reset is running is ignored: a request that fails because of the reset
     * itself must not start a second one. Call it on the main thread.
     */
    fun end(afterReset: () -> Unit): Boolean = launchReset(afterReset) { resetter.signOut() }

    /** Like [end], but also deletes the stored settings of the account ([SessionResetter.signOutAndErase]). */
    fun endAndErase(afterReset: () -> Unit): Boolean = launchReset(afterReset) { resetter.signOutAndErase() }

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

    /** The user chose to sign out. [logout] changes the auth state. */
    fun onExplicitLogout(logout: () -> Unit) = end(logout)

    /** The user chose to sign out and erase the settings of the account. [logout] changes the auth state. */
    fun onEraseLogout(logout: () -> Unit) = endAndErase(logout)

    /** The session expired. [showLogin] opens the login screen. [logout] changes the auth state. */
    fun onSessionExpired(showLogin: () -> Unit, logout: () -> Unit) = end {
        showLogin()
        logout()
    }
}
