package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.notifications.NotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import kotlin.coroutines.cancellation.CancellationException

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
 * The one place that ends a session. Both the explicit logout and the session expiry call
 * [resetSession], so neither one can leave data of the previous account behind.
 *
 * Every step runs even when an earlier step fails. The first failure is thrown at the end.
 *
 * Each view model drains its own [SessionExpirySignal] in [SessionScoped.resetSession]. The
 * view models are reset before the CSRF cache and the web session are cleared. A request
 * that fails in that short time took its [SessionExpirySignal.Token] before the reset. The
 * signal ignores that token, so the failure cannot start a second reset.
 *
 * Data that belongs to the account is cleared: the token, the notification baselines, the
 * muted topics, the subscribed groups, the group order, the last-viewed
 * times, the last destination, the CSRF cache and every view model. The blocked users stay on
 * disk, one list for each account, because Ravelry has no copy of them: [AccountScopedStore]
 * only makes the store forget the account. Device settings (theme, notification cadence and
 * switches, terms acceptance) stay.
 */
class SessionResetter(
    private val authRepository: AuthRepository,
    private val viewModels: List<SessionScoped>,
    private val accountStores: List<AccountDataStore>,
    private val accountScopedStores: List<AccountScopedStore> = emptyList(),
    private val notificationState: NotificationStateStore,
    private val platform: SessionPlatform,
    private val clearApiCache: suspend () -> Unit,
) {
    suspend fun resetSession() = run(full = true)

    /**
     * The lighter sign-out for the one-time forced re-login (issue #392): stops the sync,
     * clears the token, the API cache (CSRF) and the web session (cookies). The user settings
     * stay: group order, subscribed groups, muted topics, last-viewed times, notification
     * baselines and reminders. The account-scoped stores (blocked users) only forget which
     * account is logged in ([AccountScopedStore.detachAccount]): a different account that logs
     * in next does not see them, and the same account gets them back.
     */
    suspend fun signOutKeepingSettings() = run(full = false)

    private suspend fun run(full: Boolean) {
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
        if (!full) {
            step("clear token") { authRepository.logout() }
            accountScopedStores.forEachIndexed { index, store ->
                step("detach account store $index") { store.detachAccount() }
            }
            step("clear api cache") { clearApiCache() }
            step("clear web session") { platform.clearWebSession() }
            failure?.let { throw it }
            return
        }
        // The reminders can be cancelled only while the state that lists them still exists.
        step("cancel reminders") {
            platform.cancelReminders(notificationState.load()?.scheduledReminders.orEmpty())
        }
        step("clear delivered notifications") { platform.clearDeliveredNotifications() }
        step("clear token") { authRepository.logout() }
        accountStores.forEachIndexed { index, store ->
            step("clear store $index") { store.clearAccountData() }
        }
        accountScopedStores.forEachIndexed { index, store ->
            step("detach account store $index") { store.detachAccount() }
        }
        viewModels.forEachIndexed { index, viewModel ->
            step("reset view model $index") { viewModel.resetSession() }
        }
        step("clear api cache") { clearApiCache() }
        step("clear web session") { platform.clearWebSession() }
        failure?.let { throw it }
    }
}
