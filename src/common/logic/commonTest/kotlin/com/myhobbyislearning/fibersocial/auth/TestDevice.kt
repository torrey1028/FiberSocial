package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.feed.KeyValueGroupLastViewedStore
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupOrderStore
import com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore
import com.myhobbyislearning.fibersocial.feed.KeyValueViewStateStore
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.ForegroundSyncThrottle
import com.myhobbyislearning.fibersocial.notifications.KeyValueJoinedChatsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueMutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueSubscribedGroupsStore
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames

/**
 * One phone in a test: the stores of the app over in-memory key-value stores, opened by name
 * like the platforms do. A second [TestDevice] over the same [files] is the background sync.
 */
class TestDevice(val files: MutableMap<String, FakeKeyValueStore> = mutableMapOf()) {
    fun raw(name: String): FakeKeyValueStore = files.getOrPut(name) { FakeKeyValueStore() }

    val accounts = AccountSettings { raw(it) }

    private fun keyed(name: String): KeyValueStore = accounts.keyed(name)

    val state = KeyValueNotificationStateStore(keyed(StoreNames.NOTIFICATION_STATE))
    val muted = KeyValueMutedTopicsStore(keyed(StoreNames.NOTIFICATION_STATE))
    val subscribed = KeyValueSubscribedGroupsStore(keyed(StoreNames.NOTIFICATION_STATE))
    val throttle = ForegroundSyncThrottle(keyed(StoreNames.NOTIFICATION_STATE))
    val lastDestination = KeyValueLastDestinationStore(keyed(StoreNames.LAST_DESTINATION))
    val groupOrder = KeyValueGroupOrderStore(keyed(StoreNames.GROUP_ORDER))
    val lastViewed = KeyValueGroupLastViewedStore(keyed(StoreNames.GROUP_LAST_VIEWED))
    val viewState = KeyValueViewStateStore(keyed(StoreNames.VIEW_STATE))
    val joinedChats = KeyValueJoinedChatsStore(keyed(StoreNames.NOTIFICATION_STATE))
    val blocked = KeyValueBlockedUsersStore(raw(StoreNames.BLOCKED_USERS))

    /** The stores a sign-out and erase clears. */
    val accountStores: List<AccountDataStore> =
        listOf(state, muted, subscribed, joinedChats, lastDestination, groupOrder, lastViewed, viewState, throttle)

    val scopedStores: List<AccountScopedStore> = listOf(blocked, accounts)

    /** What the app does when the feed knows the user. */
    suspend fun logIn(accountKey: String) {
        accounts.select(accountKey)
        blocked.selectAccount(accountKey)
        subscribed.load()
    }
}
