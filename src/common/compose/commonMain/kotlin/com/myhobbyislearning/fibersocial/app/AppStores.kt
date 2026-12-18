package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.auth.AccountScopedStore
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupLastViewedStore
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupOrderStore
import com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.ForegroundSyncThrottle
import com.myhobbyislearning.fibersocial.notifications.KeyValueMutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueSubscribedGroupsStore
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

    /** The one blocked-users store of the app. */
    val blockedUsers = KeyValueBlockedUsersStore(factory(StoreNames.BLOCKED_USERS))

    fun newNotificationState() = KeyValueNotificationStateStore(factory(StoreNames.NOTIFICATION_STATE))
    fun newMutedTopics() = KeyValueMutedTopicsStore(factory(StoreNames.NOTIFICATION_STATE))
    fun newSubscribedGroups() = KeyValueSubscribedGroupsStore(factory(StoreNames.NOTIFICATION_STATE))
    fun newForegroundSyncThrottle() = ForegroundSyncThrottle(factory(StoreNames.NOTIFICATION_STATE))
    fun newLastDestination() = KeyValueLastDestinationStore(factory(StoreNames.LAST_DESTINATION))
    fun newGroupOrder() = KeyValueGroupOrderStore(factory(StoreNames.GROUP_ORDER))
    fun newGroupLastViewed() = KeyValueGroupLastViewedStore(factory(StoreNames.GROUP_LAST_VIEWED))

    // App settings. They belong to the device, not to the account, so a logout keeps them.
    fun newNotificationSettings() = KeyValueNotificationSettingsStore(factory(StoreNames.NOTIFICATION_SETTINGS))
    fun newThemeSettings() = KeyValueThemeSettingsStore(factory(StoreNames.THEME_SETTINGS))
    fun newTermsAcceptance() = KeyValueTermsAcceptanceStore(factory(StoreNames.TERMS_ACCEPTANCE))

    /** The stores that hold data of the logged-in account. A logout clears them. */
    fun newAccountStores(): List<AccountDataStore> = listOf(
        newNotificationState(),
        newMutedTopics(),
        newSubscribedGroups(),
        newLastDestination(),
        newGroupOrder(),
        newGroupLastViewed(),
        newForegroundSyncThrottle(),
    )

    /** The stores that keep one list for each account on disk. A logout keeps their data. */
    fun accountScopedStores(): List<AccountScopedStore> = listOf(blockedUsers)
}
