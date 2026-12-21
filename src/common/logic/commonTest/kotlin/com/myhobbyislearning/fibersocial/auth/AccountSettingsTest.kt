package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.KnownTopicActivity
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.storage.StoreNames
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class AccountSettingsTest {

    @Test
    fun `with no account every store reads nothing and drops writes`() = runTest {
        val device = TestDevice()

        device.groupOrder.save(listOf(1L, 2L).map(::GroupId))
        device.muted.save(setOf(TopicId(9L)))

        assertNull(device.groupOrder.load())
        assertEquals(emptySet(), device.muted.load())
        assertEquals(emptySet(), device.raw(StoreNames.GROUP_ORDER).keysOrEmpty())
    }

    @Test
    fun `two accounts on one device keep separate group order subscriptions and mutes`() = runTest {
        val device = TestDevice()

        device.logIn("1")
        device.groupOrder.save(listOf(3L, 1L).map(::GroupId))
        device.subscribed.setSubscribed(GroupId(10L), true)
        device.muted.save(setOf(TopicId(100L)))
        device.lastViewed.save(mapOf(3L to 5L).mapKeys { GroupId(it.key) })
        device.lastDestination.save(com.myhobbyislearning.fibersocial.feed.LastDestination.MyPosts)

        device.accounts.detachAccount()
        device.logIn("2")
        assertNull(device.groupOrder.load())
        assertEquals(emptySet(), device.subscribed.subscribedGroupIds.value)
        assertEquals(emptySet(), device.muted.load())
        assertNull(device.lastViewed.load())
        assertNull(device.lastDestination.load())
        device.groupOrder.save(listOf(7L).map(::GroupId))
        device.subscribed.setSubscribed(GroupId(20L), true)
        device.muted.save(setOf(TopicId(200L)))

        device.accounts.detachAccount()
        device.logIn("1")
        assertEquals(listOf(GroupId(3L), GroupId(1L)), device.groupOrder.load())
        assertEquals(setOf(GroupId(10L)), device.subscribed.subscribedGroupIds.value)
        assertEquals(setOf(TopicId(100L)), device.muted.load())
        assertEquals(mapOf(GroupId(3L) to 5L), device.lastViewed.load())

        device.accounts.detachAccount()
        device.logIn("2")
        assertEquals(listOf(GroupId(7L)), device.groupOrder.load())
        assertEquals(setOf(GroupId(20L)), device.subscribed.subscribedGroupIds.value)
        assertEquals(setOf(TopicId(200L)), device.muted.load())
    }

    @Test
    fun `the account key is case insensitive`() = runTest {
        val device = TestDevice()
        device.logIn("Alice")
        device.groupOrder.save(listOf(1L).map(::GroupId))
        device.accounts.detachAccount()

        device.logIn("alice")

        assertEquals(listOf(GroupId(1L)), device.groupOrder.load())
    }

    @Test
    fun `a second device object over the same files sees the active account`() = runTest {
        val app = TestDevice()
        app.logIn("1")
        app.groupOrder.save(listOf(4L).map(::GroupId))

        val sync = TestDevice(app.files)

        assertEquals("1", sync.accounts.active())
        assertEquals(listOf(GroupId(4L)), sync.groupOrder.load())
        app.accounts.detachAccount()
        assertNull(sync.groupOrder.load())
    }

    // The one-time move of the settings from before the settings were per account.

    private suspend fun TestDevice.seedOldSettings() {
        raw(StoreNames.GROUP_ORDER).putString("order", "[5,6]")
        raw(StoreNames.GROUP_LAST_VIEWED).putString("last_viewed", """{"5":9}""")
        raw(StoreNames.LAST_DESTINATION).putString("last_destination", """{"type":"my_posts"}""")
        raw(StoreNames.NOTIFICATION_STATE).putString("muted_topics", "[11]")
        raw(StoreNames.NOTIFICATION_STATE).putString("subscribed_groups", "[5]")
        raw(StoreNames.NOTIFICATION_STATE).putString("last_successful_sync_ms", "123")
        raw(StoreNames.NOTIFICATION_STATE).putString(
            "state",
            """{"knownTopics":{"1":{"postCount":1,"lastSeenMs":0}}}""",
        )
    }

    @Test
    fun `the first login keeps the old settings and later accounts do not get them`() = runTest {
        val device = TestDevice()
        device.seedOldSettings()

        device.logIn("1")

        assertEquals(listOf(GroupId(5L), GroupId(6L)), device.groupOrder.load())
        assertEquals(mapOf(GroupId(5L) to 9L), device.lastViewed.load())
        assertEquals(setOf(TopicId(11L)), device.muted.load())
        assertEquals(setOf(GroupId(5L)), device.subscribed.subscribedGroupIds.value)
        assertEquals(com.myhobbyislearning.fibersocial.feed.LastDestination.MyPosts, device.lastDestination.load())
        assertEquals(setOf(TopicId(1L)), device.state.load()?.knownTopics?.keys)
        // The plain keys are gone.
        assertNull(device.raw(StoreNames.GROUP_ORDER).getString("order"))
        assertNull(device.raw(StoreNames.NOTIFICATION_STATE).getString("subscribed_groups"))

        device.accounts.detachAccount()
        device.logIn("2")
        assertNull(device.groupOrder.load())
        assertEquals(emptySet(), device.subscribed.subscribedGroupIds.value)
    }

    @Test
    fun `the move runs once even when an account that had no settings logs in later`() = runTest {
        val device = TestDevice()
        device.logIn("1")
        device.accounts.detachAccount()
        // Something writes a plain key after the move (it cannot happen in the app).
        device.raw(StoreNames.GROUP_ORDER).putString("order", "[1]")

        device.logIn("2")

        assertNull(device.groupOrder.load())
        assertEquals("[1]", device.raw(StoreNames.GROUP_ORDER).getString("order"))
    }

    @Test
    fun `when nobody is signed in the next account that logs in gets the old settings`() = runTest {
        val device = TestDevice()
        device.seedOldSettings()

        // Nothing reads the old settings while no account is active.
        assertNull(device.groupOrder.load())
        device.logIn("9")

        assertEquals(listOf(GroupId(5L), GroupId(6L)), device.groupOrder.load())
    }

    @Test
    fun `an interrupted move is finished for the same account even when another logs in first`() = runTest {
        val device = TestDevice()
        device.seedOldSettings()
        // The state of a crash: the owner is written and one value is copied but not removed.
        device.raw(StoreNames.ACCOUNT_SETTINGS).putString("migration_owner", "1")
        device.raw(StoreNames.GROUP_ORDER).putString("acct:1:order", "[5,6]")

        device.logIn("2")

        assertNull(device.groupOrder.load())
        assertNull(device.raw(StoreNames.GROUP_ORDER).getString("order"))
        device.accounts.detachAccount()
        device.logIn("1")
        assertEquals(listOf(GroupId(5L), GroupId(6L)), device.groupOrder.load())
        assertEquals(setOf(TopicId(11L)), device.muted.load())
    }

    @Test
    fun `an interrupted move does not overwrite a value that is already under the account key`() = runTest {
        val device = TestDevice()
        device.raw(StoreNames.GROUP_ORDER).putString("order", "[1]")
        device.raw(StoreNames.ACCOUNT_SETTINGS).putString("migration_owner", "1")
        device.raw(StoreNames.GROUP_ORDER).putString("acct:1:order", "[2]")

        device.logIn("1")

        assertEquals(listOf(GroupId(2L)), device.groupOrder.load())
    }

    @Test
    fun `a fresh install has nothing to move`() = runTest {
        val device = TestDevice()

        device.logIn("1")

        assertNull(device.groupOrder.load())
        assertEquals(emptySet(), device.subscribed.subscribedGroupIds.value)
    }

    @Test
    fun `the keys of the stores match the list of keys that the move knows`() = runTest {
        // Written with no account selected, the stores would drop their writes: so write
        // through plain stores over the same names, the way a version before this one did.
        val plain = mutableMapOf<String, com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore>()
        fun open(name: String) = plain.getOrPut(name) { com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore() }
        com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore(open(StoreNames.NOTIFICATION_STATE))
            .save(NotificationState(knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(1, 0))))
        com.myhobbyislearning.fibersocial.notifications.KeyValueMutedTopicsStore(open(StoreNames.NOTIFICATION_STATE)).save(setOf(TopicId(1L)))
        com.myhobbyislearning.fibersocial.notifications.KeyValueSubscribedGroupsStore(open(StoreNames.NOTIFICATION_STATE))
            .setSubscribed(GroupId(1L), true)
        com.myhobbyislearning.fibersocial.notifications.ForegroundSyncThrottle(open(StoreNames.NOTIFICATION_STATE)).recordSuccess()
        com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore(open(StoreNames.LAST_DESTINATION))
            .save(com.myhobbyislearning.fibersocial.feed.LastDestination.MyPosts)
        com.myhobbyislearning.fibersocial.feed.KeyValueGroupOrderStore(open(StoreNames.GROUP_ORDER)).save(listOf(1L).map(::GroupId))
        com.myhobbyislearning.fibersocial.feed.KeyValueGroupLastViewedStore(open(StoreNames.GROUP_LAST_VIEWED)).save(mapOf(1L to 1L).mapKeys { GroupId(it.key) })

        val written = plain.flatMap { (name, store) -> store.keysOrEmpty().map { name to it } }.toSet()

        assertEquals(AccountSettings.LEGACY_KEYS.toSet(), written)
    }

    @Test
    fun `the account key is the user id when the response has one so a rename keeps the settings`() = runTest {
        val device = TestDevice()
        device.logIn(RavelryUser(username = Username("Alice"), id = 7L).accountKey)
        device.groupOrder.save(listOf(3L).map(::GroupId))
        device.accounts.detachAccount()

        device.logIn(RavelryUser(username = Username("AliceRenamed"), id = 7L).accountKey)

        assertEquals("7", device.accounts.active())
        assertEquals(listOf(GroupId(3L)), device.groupOrder.load())
    }
}
