package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.auth.AccountScopedStore
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupLastViewedStore
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupOrderStore
import com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.ForegroundSyncThrottle
import com.myhobbyislearning.fibersocial.notifications.KeyValueMutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueSubscribedGroupsStore
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.settings.KeyValueTermsAcceptanceStore
import com.myhobbyislearning.fibersocial.settings.KeyValueThemeSettingsStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Builds the stores of the app from one [factory] that opens a [KeyValueStore] by name.
 * Android passes its plain `SharedPreferences` factory. iOS passes its `NSUserDefaults`
 * factory. The names come from [StoreNames], so both platforms use the same layout.
 *
 * Each `new...` function returns a fresh instance. They all share the persisted data, so a
 * fresh instance is fine. The exception is [blockedUsers]: the feed, the UI and the session
 * reset must use the same instance, because it holds the selected account in memory.
 */
class AppStores(private val factory: (name: String) -> KeyValueStore) {

    /**
     * Which account is signed in. The stores below that belong to an account read and write
     * that account's keys; with no account they read nothing and drop writes.
     */
    val accountSettings = AccountSettings(factory)

    /** The one blocked-users store of the app. */
    val blockedUsers = KeyValueBlockedUsersStore(factory(StoreNames.BLOCKED_USERS))

    /**
     * Makes [accountKey] (`RavelryUser.accountKey`) the active account of every per-account
     * store. Call it before any setting of the account is read.
     */
    suspend fun selectAccount(accountKey: String) {
        selection.withLock {
            accountSettings.select(accountKey)
            blockedUsers.selectAccount(accountKey)
        }
    }

    // One lock for the whole select and for the detach and erase of the session reset. Each store
    // has its own lock, but a sign-out between the two selects would run the detach of the blocked
    // users first, and the late select would then leave the old account selected there.
    private val selection = Mutex()

    private fun AccountScopedStore.serialized() = SerializedAccountStore(this, selection)

    // The settings of the signed-in account: stored once for each account.
    fun newNotificationState() = KeyValueNotificationStateStore(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newMutedTopics() = KeyValueMutedTopicsStore(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newSubscribedGroups() = KeyValueSubscribedGroupsStore(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newForegroundSyncThrottle() = ForegroundSyncThrottle(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newLastDestination() = KeyValueLastDestinationStore(accountSettings.keyed(StoreNames.LAST_DESTINATION))
    fun newGroupOrder() = KeyValueGroupOrderStore(accountSettings.keyed(StoreNames.GROUP_ORDER))
    fun newGroupLastViewed() = KeyValueGroupLastViewedStore(accountSettings.keyed(StoreNames.GROUP_LAST_VIEWED))

    /**
     * The reminders listed in the notification state before the settings were kept for each
     * account (the plain `state` key). A sign-out with no active account cancels these.
     */
    suspend fun legacyScheduledReminders(): List<ScheduledReminder> =
        KeyValueNotificationStateStore(factory(StoreNames.NOTIFICATION_STATE)).load()?.scheduledReminders.orEmpty()

    // App settings. They belong to the device, not to the account, so no sign-out touches them.
    fun newNotificationSettings() = KeyValueNotificationSettingsStore(factory(StoreNames.NOTIFICATION_SETTINGS))
    fun newThemeSettings() = KeyValueThemeSettingsStore(factory(StoreNames.THEME_SETTINGS))
    fun newTermsAcceptance() = KeyValueTermsAcceptanceStore(factory(StoreNames.TERMS_ACCEPTANCE))

    /** The stores of the signed-in account's settings. Only "sign out and erase settings" clears them. */
    fun newAccountStores(): List<AccountDataStore> = listOf(
        newNotificationState(),
        newMutedTopics(),
        newSubscribedGroups(),
        newLastDestination(),
        newGroupOrder(),
        newGroupLastViewed(),
        newForegroundSyncThrottle(),
    )

    /**
     * The stores that know which account is active. Every sign-out detaches them, and keeps
     * their data. "Sign out and erase settings" erases the active account's blocked users.
     */
    fun accountScopedStores(): List<AccountScopedStore> = listOf(blockedUsers.serialized(), accountSettings.serialized())
}

/** [store] with its detach and erase run under [lock], the lock of [AppStores.selectAccount]. */
class SerializedAccountStore(val store: AccountScopedStore, private val lock: Mutex) : AccountScopedStore {
    override suspend fun detachAccount() = lock.withLock { store.detachAccount() }
    override suspend fun eraseActiveAccount() = lock.withLock { store.eraseActiveAccount() }
}
