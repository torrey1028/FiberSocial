package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyValueNotificationStateStoreTest {
    @Test
    fun `load returns null when nothing saved`() = runTest {
        assertNull(KeyValueNotificationStateStore(FakeKeyValueStore()).load())
    }

    @Test
    fun `save then load round-trips`() = runTest {
        val store = KeyValueNotificationStateStore(FakeKeyValueStore())
        val state = NotificationState(
            knownEvents = mapOf("cozy-meetup" to 123L),
            scheduledReminders = listOf(
                ScheduledReminder("cozy-meetup", "Cozy Meetup", 456L, ReminderKind.SOON),
            ),
        )
        store.save(state)
        assertEquals(state, store.load())
    }

    @Test
    fun `corrupt data degrades to null`() = runTest {
        val fake = FakeKeyValueStore()
        fake.putString("state", "not json")
        assertNull(KeyValueNotificationStateStore(fake).load())
    }

    @Test
    fun `state persisted before knownTopics existed still loads`() = runTest {
        // JSON captured from the pre-my-posts schema: no knownTopics key.
        val fake = FakeKeyValueStore()
        fake.putString(
            "state",
            """{"knownEvents":{"cozy-meetup":123},"scheduledReminders":[]}""",
        )
        val state = KeyValueNotificationStateStore(fake).load()
        assertEquals(mapOf("cozy-meetup" to 123L), state?.knownEvents)
        assertEquals(emptyMap(), state?.knownTopics)
    }

    @Test
    fun `state persisted before knownGroups existed still loads`() = runTest {
        val fake = FakeKeyValueStore()
        fake.putString(
            "state",
            """{"knownEvents":{"cozy-meetup":123},"scheduledReminders":[],"knownTopics":{}}""",
        )
        val state = KeyValueNotificationStateStore(fake).load()
        assertEquals(emptyMap(), state?.knownGroups)
    }

    @Test
    fun `knownGroups round-trips`() = runTest {
        val store = KeyValueNotificationStateStore(FakeKeyValueStore())
        val state = NotificationState(
            knownGroups = mapOf(GroupId(1L) to KnownGroupPosts(latestActivityMs = 123L, lastSeenMs = 456L)),
        )
        store.save(state)
        assertEquals(state, store.load())
    }

    @Test
    fun `knownTopics round-trips`() = runTest {
        val store = KeyValueNotificationStateStore(FakeKeyValueStore())
        val state = NotificationState(
            knownTopics = mapOf(TopicId(500L) to KnownTopicActivity(postCount = 7, lastSeenMs = 123L)),
        )
        store.save(state)
        assertEquals(state, store.load())
    }
}

class KeyValueNotificationSettingsStoreTest {
    @Test
    fun `load defaults when nothing saved`() = runTest {
        val store = KeyValueNotificationSettingsStore(FakeKeyValueStore())
        assertEquals(NotificationSettings.DEFAULT_POLL_CADENCE, store.load().effectivePollCadence)
    }

    @Test
    fun `save then load round-trips`() = runTest {
        val store = KeyValueNotificationSettingsStore(FakeKeyValueStore())
        store.save(NotificationSettings(pollCadence = PollCadence.ONCE_A_DAY))
        assertEquals(PollCadence.ONCE_A_DAY, store.load().effectivePollCadence)
    }

    @Test
    fun `corrupt data degrades to defaults`() = runTest {
        val fake = FakeKeyValueStore()
        fake.putString("settings", "not json")
        assertEquals(
            NotificationSettings.DEFAULT_POLL_CADENCE,
            KeyValueNotificationSettingsStore(fake).load().effectivePollCadence,
        )
    }
}

class KeyValueMutedTopicsStoreTest {
    @Test
    fun `load returns empty when nothing saved`() = runTest {
        assertEquals(emptySet(), KeyValueMutedTopicsStore(FakeKeyValueStore()).load())
    }

    @Test
    fun `save then load round-trips`() = runTest {
        val store = KeyValueMutedTopicsStore(FakeKeyValueStore())
        store.save(setOf(TopicId(500L), TopicId(731L)))
        assertEquals(setOf(TopicId(500L), TopicId(731L)), store.load())
    }

    @Test
    fun `corrupt data degrades to empty`() = runTest {
        val fake = FakeKeyValueStore()
        fake.putString("muted_topics", "not json")
        assertEquals(emptySet(), KeyValueMutedTopicsStore(fake).load())
    }

    @Test
    fun `it shares the state store without colliding on keys`() = runTest {
        // Both stores are backed by the same KeyValueStore in production (they use
        // distinct keys); saving one must not disturb the other.
        val backing = FakeKeyValueStore()
        KeyValueNotificationStateStore(backing).save(
            NotificationState(knownTopics = mapOf(TopicId(500L) to KnownTopicActivity(7, 123L))),
        )
        KeyValueMutedTopicsStore(backing).save(setOf(TopicId(500L)))

        assertEquals(setOf(TopicId(500L)), KeyValueMutedTopicsStore(backing).load())
        assertEquals(
            mapOf(TopicId(500L) to KnownTopicActivity(7, 123L)),
            KeyValueNotificationStateStore(backing).load()?.knownTopics,
        )
    }

    @Test
    fun `mutate applies the transform and persists the result`() = runTest {
        val store = KeyValueMutedTopicsStore(FakeKeyValueStore())
        store.save(setOf(TopicId(500L)))

        val result = store.mutate { it + TopicId(731L) }

        assertEquals(setOf(TopicId(500L), TopicId(731L)), result)
        assertEquals(setOf(TopicId(500L), TopicId(731L)), store.load())
    }

    @Test
    fun `mutate serializes concurrent read-modify-write across separate store instances`() = runTest {
        // The UI's mute toggle and the background sync's retention pruning each construct
        // their own KeyValueMutedTopicsStore instance over the same backing store — this
        // is exactly that shape. A YieldingKeyValueStore forces a real suspension point
        // between the load and the save inside mutate(), so without mutate()'s companion-
        // object-wide lock, both coroutines would read the pre-mutation set and the second
        // save would silently clobber the first (issue #338 review finding).
        val backing = YieldingKeyValueStore(FakeKeyValueStore())
        val storeA = KeyValueMutedTopicsStore(backing)
        val storeB = KeyValueMutedTopicsStore(backing)

        coroutineScope {
            launch { storeA.mutate { it + TopicId(500L) } }
            launch { storeB.mutate { it + TopicId(731L) } }
        }

        assertEquals(setOf(TopicId(500L), TopicId(731L)), storeA.load())
    }
}

class KeyValueSubscribedGroupsStoreTest {

    @Test
    fun `nothing is subscribed before anything is saved`() = runTest {
        val store = KeyValueSubscribedGroupsStore(FakeKeyValueStore())
        store.load()
        assertEquals(emptySet(), store.subscribedGroupIds.value)
    }

    @Test
    fun `subscribing publishes immediately and survives a reload`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueSubscribedGroupsStore(backing)
        store.setSubscribed(GroupId(1L), subscribed = true)

        assertEquals(setOf(GroupId(1L)), store.subscribedGroupIds.value)
        val reloaded = KeyValueSubscribedGroupsStore(backing)
        reloaded.load()
        assertEquals(setOf(GroupId(1L)), reloaded.subscribedGroupIds.value)
    }

    @Test
    fun `unsubscribing removes just that group`() = runTest {
        val store = KeyValueSubscribedGroupsStore(FakeKeyValueStore())
        store.setSubscribed(GroupId(1L), subscribed = true)
        store.setSubscribed(GroupId(2L), subscribed = true)
        store.setSubscribed(GroupId(1L), subscribed = false)

        assertEquals(setOf(GroupId(2L)), store.subscribedGroupIds.value)
    }

    @Test
    fun `retainAll drops subscriptions to groups the user has left`() = runTest {
        val store = KeyValueSubscribedGroupsStore(FakeKeyValueStore())
        store.setSubscribed(GroupId(1L), subscribed = true)
        store.setSubscribed(GroupId(2L), subscribed = true)

        store.retainAll(setOf(2L).map(::GroupId).toSet())

        assertEquals(setOf(GroupId(2L)), store.subscribedGroupIds.value)
    }

    @Test
    fun `corrupt data degrades to nothing subscribed`() = runTest {
        val fake = FakeKeyValueStore()
        fake.putString("subscribed_groups", "not json")
        val store = KeyValueSubscribedGroupsStore(fake)
        store.load()
        assertEquals(emptySet(), store.subscribedGroupIds.value)
    }

    @Test
    fun `it does not collide with the state or muted-topics stores`() = runTest {
        // All three share one KeyValueStore in production, keyed apart.
        val backing = FakeKeyValueStore()
        KeyValueNotificationStateStore(backing).save(
            NotificationState(knownGroups = mapOf(GroupId(1L) to KnownGroupPosts(123L, 456L))),
        )
        KeyValueMutedTopicsStore(backing).save(setOf(TopicId(500L)))
        val store = KeyValueSubscribedGroupsStore(backing)
        store.setSubscribed(GroupId(1L), subscribed = true)

        assertEquals(setOf(GroupId(1L)), store.subscribedGroupIds.value)
        assertEquals(setOf(TopicId(500L)), KeyValueMutedTopicsStore(backing).load())
        assertEquals(
            mapOf(GroupId(1L) to KnownGroupPosts(123L, 456L)),
            KeyValueNotificationStateStore(backing).load()?.knownGroups,
        )
    }

    @Test
    fun `concurrent subscribes across separate instances do not clobber each other`() = runTest {
        // Same shape as the muted-topics test above: the UI's bell tap and the sync's
        // retainAll each hold their own instance over one backing store.
        val backing = YieldingKeyValueStore(FakeKeyValueStore())
        val storeA = KeyValueSubscribedGroupsStore(backing)
        val storeB = KeyValueSubscribedGroupsStore(backing)

        coroutineScope {
            launch { storeA.setSubscribed(GroupId(1L), subscribed = true) }
            launch { storeB.setSubscribed(GroupId(2L), subscribed = true) }
        }

        val reloaded = KeyValueSubscribedGroupsStore(backing)
        reloaded.load()
        assertEquals(setOf(GroupId(1L), GroupId(2L)), reloaded.subscribedGroupIds.value)
    }
}

/** Wraps a [KeyValueStore], yielding before every call to force real interleaving in tests. */
private class YieldingKeyValueStore(private val delegate: KeyValueStore) : KeyValueStore {
    override suspend fun getString(key: String): String? {
        yield()
        return delegate.getString(key)
    }

    override suspend fun putString(key: String, value: String) {
        yield()
        delegate.putString(key, value)
    }

    override suspend fun remove(key: String) {
        yield()
        delegate.remove(key)
    }
}
