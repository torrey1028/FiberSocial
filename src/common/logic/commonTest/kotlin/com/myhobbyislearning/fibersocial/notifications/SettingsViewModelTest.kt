@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.LastDestination
import com.myhobbyislearning.fibersocial.feed.LastDestinationStore
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class GatedSettingsStore(
    var stored: NotificationSettings = NotificationSettings(),
    private val gate: CompletableDeferred<Unit>? = null,
) : NotificationSettingsStore {
    var loads = 0
    override suspend fun load(): NotificationSettings { loads++; return stored }
    override suspend fun save(settings: NotificationSettings) {
        gate?.await()
        stored = settings
    }
}

private class GatedSubscribedStore(private val gate: CompletableDeferred<Unit>? = null) : SubscribedGroupsStore {
    private val ids = MutableStateFlow<Set<GroupId>>(emptySet())
    override val subscribedGroupIds: StateFlow<Set<GroupId>> = ids
    override suspend fun load() = Unit
    override suspend fun setSubscribed(groupId: GroupId, subscribed: Boolean) {
        gate?.await()
        ids.value = if (subscribed) ids.value + groupId else ids.value - groupId
    }
    override suspend fun retainAll(groupIds: Set<GroupId>) = Unit
}

private class GatedDestinationStore(private val gate: CompletableDeferred<Unit>? = null) : LastDestinationStore {
    var stored: LastDestination? = null
    override suspend fun load() = stored
    override suspend fun save(destination: LastDestination) {
        gate?.await()
        stored = destination
    }
}

private fun TestScope.appScope(errors: MutableList<Throwable> = mutableListOf()) =
    CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler) + CoroutineExceptionHandler { _, e -> errors += e })

class SettingsViewModelTest {
    @Test
    fun `settings are null until load`() = runTest {
        val vm = SettingsViewModel(appScope(), GatedSettingsStore())
        assertNull(vm.settings.value)
        vm.load()
        assertEquals(NotificationSettings(), vm.settings.value)
    }

    @Test
    fun `load reads the store only once`() = runTest {
        val store = GatedSettingsStore()
        val vm = SettingsViewModel(appScope(), store)
        vm.load()
        vm.load()
        assertEquals(1, store.loads)
    }

    @Test
    fun `update while loading does nothing`() = runTest {
        val store = GatedSettingsStore()
        val vm = SettingsViewModel(appScope(), store)
        vm.update { it.copy(eventRemindersEnabled = false) }
        advanceUntilIdle()
        assertNull(vm.settings.value)
        assertTrue(store.stored.eventRemindersEnabled)
    }

    @Test
    fun `update changes the value before the write lands and then saves it`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedSettingsStore(gate = gate)
        val vm = SettingsViewModel(appScope(), store)
        vm.load()

        vm.update { it.copy(eventRemindersEnabled = false) }
        assertFalse(vm.settings.value!!.eventRemindersEnabled)
        runCurrent()
        assertTrue(store.stored.eventRemindersEnabled)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(store.stored.eventRemindersEnabled)
    }

    @Test
    fun `update completes after the caller scope is cancelled`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedSettingsStore(gate = gate)
        val scope = appScope()
        val vm = SettingsViewModel(scope, store)
        vm.load()

        vm.update { it.copy(eventRemindersEnabled = false) }
        runCurrent()
        scope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(store.stored.eventRemindersEnabled)
    }

    @Test
    fun `two updates keep both changes`() = runTest {
        val store = GatedSettingsStore()
        val vm = SettingsViewModel(appScope(), store)
        vm.load()
        vm.update { it.copy(eventRemindersEnabled = false) }
        vm.update { it.copy(groupPostsEnabled = false) }
        advanceUntilIdle()
        assertFalse(store.stored.eventRemindersEnabled)
        assertFalse(store.stored.groupPostsEnabled)
    }

    @Test
    fun `setSubscribed subscribes and unsubscribes`() = runTest {
        val store = GatedSubscribedStore()
        val vm = SettingsViewModel(appScope(), subscribedGroupsStore = store)
        vm.setSubscribed(GroupId(3L), true)
        advanceUntilIdle()
        assertEquals(setOf(GroupId(3L)), store.subscribedGroupIds.value)
        vm.setSubscribed(GroupId(3L), false)
        advanceUntilIdle()
        assertEquals(emptySet(), store.subscribedGroupIds.value)
    }

    @Test
    fun `setSubscribed completes after the caller scope is cancelled`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedSubscribedStore(gate)
        val scope = appScope()
        val vm = SettingsViewModel(scope, subscribedGroupsStore = store)

        vm.setSubscribed(GroupId(3L), true)
        runCurrent()
        scope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(setOf(GroupId(3L)), store.subscribedGroupIds.value)
    }

    @Test
    fun `saveLastDestination stores the destination`() = runTest {
        val store = GatedDestinationStore()
        val vm = SettingsViewModel(appScope(), lastDestinationStore = store)
        vm.saveLastDestination(LastDestination.Messages)
        advanceUntilIdle()
        assertEquals(LastDestination.Messages, store.stored)
    }

    @Test
    fun `saveLastDestination completes after the caller scope is cancelled`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedDestinationStore(gate)
        val scope = appScope()
        val vm = SettingsViewModel(scope, lastDestinationStore = store)

        vm.saveLastDestination(LastDestination.Messages)
        runCurrent()
        scope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(LastDestination.Messages, store.stored)
    }

    @Test
    fun `writes without stores do nothing`() = runTest {
        val vm = SettingsViewModel(appScope())
        vm.load()
        vm.setSubscribed(GroupId(1L), true)
        vm.saveLastDestination(LastDestination.Messages)
        advanceUntilIdle()
        assertNull(vm.settings.value)
    }

    @Test
    fun `a failed settings save is reported to the scope and keeps the optimistic value`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedSettingsStore(gate = gate)
        val errors = mutableListOf<Throwable>()
        val vm = SettingsViewModel(appScope(errors), store)
        vm.load()

        vm.update { it.copy(eventRemindersEnabled = false) }
        runCurrent()
        gate.completeExceptionally(IllegalStateException("disk full"))
        advanceUntilIdle()

        assertEquals(listOf("disk full"), errors.map { it.message })
        assertFalse(vm.settings.value!!.eventRemindersEnabled)
        assertTrue(store.stored.eventRemindersEnabled)
    }

    @Test
    fun `a failed subscribe is reported to the scope`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedSubscribedStore(gate)
        val errors = mutableListOf<Throwable>()
        val vm = SettingsViewModel(appScope(errors), subscribedGroupsStore = store)

        vm.setSubscribed(GroupId(3L), true)
        runCurrent()
        gate.completeExceptionally(IllegalStateException("disk full"))
        advanceUntilIdle()

        assertEquals(listOf("disk full"), errors.map { it.message })
        assertEquals(emptySet(), store.subscribedGroupIds.value)
    }

    @Test
    fun `a failed last destination save is reported to the scope`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedDestinationStore(gate)
        val errors = mutableListOf<Throwable>()
        val vm = SettingsViewModel(appScope(errors), lastDestinationStore = store)

        vm.saveLastDestination(LastDestination.Messages)
        runCurrent()
        gate.completeExceptionally(IllegalStateException("disk full"))
        advanceUntilIdle()

        assertEquals(listOf("disk full"), errors.map { it.message })
        assertNull(store.stored)
    }
}
