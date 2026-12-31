package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.notifications.NotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** The longest a session reset waits for Ravelry to name the signed-in account. An orchestrator default. */
internal const val IDENTIFY_ACCOUNT_TIMEOUT_MS = 5_000L

/** The longest a session reset waits for the leave request of a joined chat room. An orchestrator default. */
internal const val LEAVE_CHAT_TIMEOUT_MS = 5_000L

/** The parts of a session reset that only the operating system can do. */
interface SessionPlatform {
    /** Stops the periodic sync and any sync that is running or queued. */
    suspend fun cancelBackgroundSync()

    /** Cancels the OS alarms or pending notifications of [reminders]. */
    suspend fun cancelReminders(reminders: List<ScheduledReminder>)

    /** Removes the notifications of the app that are still in the notification list. */
    suspend fun clearDeliveredNotifications()

    /** Removes the cookies and the other data of every web view of the app. */
    suspend fun clearWebSession()
}

/**
 * The one place that ends a session. The explicit sign-out, "sign out and erase settings",
 * the session expiry and the forced re-login of issue #392 all run [run], so they cannot
 * differ except in what they do with the settings.
 *
 * Every step runs even when an earlier step fails. The first failure is thrown at the end.
 *
 * Each view model drains its own [SessionExpirySignal] in [SessionScoped.resetSession]. The
 * view models are reset before the stores are touched, and before the CSRF cache and the web
 * session are cleared. A request that fails in that short time took its
 * [SessionExpirySignal.Token] before the reset. The signal ignores that token, so the failure
 * cannot start a second reset. A request of the old account that is still running also drops
 * its store writes (the view models check their session generation).
 *
 * Both sign-outs stop the sync, cancel the reminders and delete the notifications that are
 * shown, clear the token, the CSRF cache, the cookies and every view model, and detach the
 * account from the stores. The settings of the account are the only difference:
 *  - [signOut] keeps them on disk, for every account of the device ([AccountSettings]). The
 *    next login of the same account gets them back. A different account starts with its own.
 *    The reminders are cancelled with the OS, so the list of scheduled reminders is emptied in
 *    the kept state. The next sync of that account plans them again.
 *  - [signOutAndErase] also deletes the settings of the account that was signed in: the
 *    token-independent data of [accountStores] and the blocked users. The settings of the
 *    other accounts on the device stay.
 *
 * Device settings (theme, notification cadence and switches, terms acceptance) stay in both.
 */
class SessionResetter(
    private val authRepository: AuthRepository,
    private val viewModels: List<SessionScoped>,
    private val accountStores: List<AccountDataStore>,
    private val accountScopedStores: List<AccountScopedStore> = emptyList(),
    private val notificationState: NotificationStateStore,
    private val platform: SessionPlatform,
    private val clearApiCache: suspend () -> Unit,
    /**
     * Selects the account of the token when no account is active (the forced sign-out of issue
     * #392 on the first launch after the update, before the feed selected it). The legacy
     * settings then go to the account that was signed in. A failure is logged and ignored.
     */
    private val identifyAccount: suspend () -> Unit = {},
    /** The reminders listed in the old, plain notification state, used when no account is active. */
    private val legacyReminders: suspend () -> List<ScheduledReminder> = { emptyList() },
    /**
     * Leaves the joined chat room, if any: clears it and makes the leave request. It runs before
     * the token is cleared, because the request needs the session, and in both sign-outs, because
     * a joined room must not outlive the sign-out even when the settings stay. A failure or a
     * wait of more than [LEAVE_CHAT_TIMEOUT_MS] is logged and never blocks the sign-out.
     *
     * With no active account (the forced sign-out when the account could not be identified)
     * nothing is left and nothing is cleared, because the stored room is per account. The
     * cold-start clear of chat-7e/7f covers that case.
     */
    private val leaveJoinedChat: suspend () -> Unit = {},
) {
    /** Signs out and keeps the settings of every account. */
    suspend fun signOut() = run(erase = false)

    /** Signs out and deletes the stored settings of the account that was signed in (only that one). */
    suspend fun signOutAndErase() = run(erase = true)

    private suspend fun run(erase: Boolean) {
        var failure: Exception? = null
        suspend fun step(name: String, action: suspend () -> Unit) {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("session reset step \"$name\" failed", e)
                if (failure == null) failure = e
            }
        }

        // Stop background work first, so a running sync cannot write state of the old account.
        step("cancel background sync") { platform.cancelBackgroundSync() }
        // Bump the sign-out count now, so a sync cycle that is still running is refused from here
        // on, also before the notifications and the stores are cleared.
        AccountSelection.endSession {}
        // The view models next: from now on a request of the old account that is still
        // running drops its store writes.
        viewModels.forEachIndexed { index, viewModel ->
            step("reset view model $index") { viewModel.resetSession() }
        }
        // With no active account, ask Ravelry who is signed in, so that the account's own state
        // is readable below. When that fails, the old plain state still lists the reminders.
        // A short limit: offline, the sign-out must not wait for the HTTP timeouts.
        try {
            withTimeout(IDENTIFY_ACCOUNT_TIMEOUT_MS) { identifyAccount() }
        } catch (e: TimeoutCancellationException) {
            AppLog.error("session reset could not identify the account in time", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("session reset could not identify the account", e)
        }
        // While the session is valid and the account is readable: the leave request needs both.
        // Best effort, with a short limit, so an offline sign-out is not held up.
        try {
            withTimeout(LEAVE_CHAT_TIMEOUT_MS) { leaveJoinedChat() }
        } catch (e: TimeoutCancellationException) {
            AppLog.error("session reset could not leave the chat room in time", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("session reset could not leave the chat room", e)
        }
        // The reminders can be cancelled only while the state that lists them is still readable.
        step("cancel reminders") {
            val listed = notificationState.load()?.scheduledReminders ?: legacyReminders()
            platform.cancelReminders(listed)
        }
        if (!erase) {
            step("forget scheduled reminders") {
                notificationState.load()?.let {
                    if (it.scheduledReminders.isNotEmpty()) notificationState.save(it.copy(scheduledReminders = emptyList()))
                }
            }
        }
        step("clear delivered notifications") { platform.clearDeliveredNotifications() }
        if (erase) {
            accountStores.forEachIndexed { index, store ->
                step("clear store $index") { store.clearAccountData() }
            }
            accountScopedStores.forEachIndexed { index, store ->
                step("erase account store $index") { store.eraseActiveAccount() }
            }
        }
        // Before the token is cleared, and after the erase (a store reads the active account, so
        // it must still be active above). A process that dies between the two steps then leaves
        // a token with no account, never an account with no token: the next sync of a token
        // selects its own account.
        accountScopedStores.forEachIndexed { index, store ->
            step("detach account store $index") { store.detachAccount() }
        }
        step("clear token") { authRepository.logout() }
        // Again, after the token is cleared: a sync cycle that read the sign-out count between the
        // first detach and the clear would otherwise still select its account. Detach is idempotent.
        // This pass also bumps the count, so such a cycle is refused.
        accountScopedStores.forEachIndexed { index, store ->
            step("detach account store $index again") { store.detachAccount() }
        }
        step("clear api cache") { clearApiCache() }
        step("clear web session") { platform.clearWebSession() }
        failure?.let { throw it }
    }
}
