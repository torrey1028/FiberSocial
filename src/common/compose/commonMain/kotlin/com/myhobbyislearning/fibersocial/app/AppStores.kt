package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.auth.AccountScopedStore
import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupLastViewedStore
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupOrderStore
import com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore
import com.myhobbyislearning.fibersocial.feed.KeyValueViewStateStore
import com.myhobbyislearning.fibersocial.groups.KeyValueGroupMapStore
import com.myhobbyislearning.fibersocial.groups.KeyValueGroupMembershipsStore
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.ForegroundSyncThrottle
import com.myhobbyislearning.fibersocial.notifications.KeyValueJoinedChatsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueMutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueSubscribedGroupsStore
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.settings.KeyValueTermsAcceptanceStore
import com.myhobbyislearning.fibersocial.settings.KeyValueThemeSettingsStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames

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
     * that account's keys; with no account they read nothing and drop writes. Sign-out must
     * go through [accountScopedStores], not this store's own detach/erase calls, so no
     * account-scoped store is missed.
     */
    val accountSettings = AccountSettings(factory)

    /**
     * The one blocked-users store of the app. Sign-out detaches and erases it through
     * [accountScopedStores]; do not call its detach/erase directly.
     */
    val blockedUsers = KeyValueBlockedUsersStore(factory(StoreNames.BLOCKED_USERS))

    /**
     * Makes [accountKey] (`RavelryUser.accountKey`) the active account of every per-account
     * store. Call it before any setting of the account is read.
     *
     * [expectedGeneration] is [AccountSelection.generation] as read before the work that named
     * the account. A sign-out since then makes the select a no-op, so a slow caller cannot
     * select the old account after the reset (it returns false). The select runs under the one
     * lock of [AccountSelection]: the detach and erase of both stores take it too, so a sign-out
     * cannot run between the two selects. The background sync shares that lock, because it has
     * its own stores.
     */
    suspend fun selectAccount(
        accountKey: String,
        expectedGeneration: Long,
    ): Boolean = AccountSelection.selectIf(expectedGeneration) {
        accountSettings.select(accountKey)
        blockedUsers.selectAccount(accountKey)
    }

    // The settings of the signed-in account: stored once for each account.
    fun newNotificationState() = KeyValueNotificationStateStore(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newMutedTopics() = KeyValueMutedTopicsStore(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newSubscribedGroups() = KeyValueSubscribedGroupsStore(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newJoinedChats() = KeyValueJoinedChatsStore(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newForegroundSyncThrottle() = ForegroundSyncThrottle(accountSettings.keyed(StoreNames.NOTIFICATION_STATE))
    fun newLastDestination() = KeyValueLastDestinationStore(accountSettings.keyed(StoreNames.LAST_DESTINATION))
    fun newGroupOrder() = KeyValueGroupOrderStore(accountSettings.keyed(StoreNames.GROUP_ORDER))
    fun newGroupLastViewed() = KeyValueGroupLastViewedStore(accountSettings.keyed(StoreNames.GROUP_LAST_VIEWED))
    fun newGroupMemberships() = KeyValueGroupMembershipsStore(accountSettings.keyed(StoreNames.GROUP_MEMBERSHIPS))

    /** The saved group map. The same for every account, so no sign-out clears it. */
    fun newGroupMap() = KeyValueGroupMapStore(factory(StoreNames.GROUP_MAP))
    fun newViewState() = KeyValueViewStateStore(accountSettings.keyed(StoreNames.VIEW_STATE))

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
        newJoinedChats(),
        newLastDestination(),
        newGroupOrder(),
        newGroupLastViewed(),
        newViewState(),
        newGroupMemberships(),
        newForegroundSyncThrottle(),
    )

    /**
     * The stores that know which account is active. Every sign-out detaches them, and keeps
     * their data. "Sign out and erase settings" erases the active account's blocked users.
     */
    fun accountScopedStores(): List<AccountScopedStore> = listOf(blockedUsers, accountSettings)
}
