@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.myhobbyislearning.fibersocial.moderation

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.MutedTopicsStore
import com.myhobbyislearning.fibersocial.feed.models.TopicId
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

/** Blocked-users store whose writes wait on [gate], so a test can cancel the caller mid-write. */
private class GatedBlockedUsersStore(private var gate: CompletableDeferred<Unit>? = null) : BlockedUsersStore {
    fun useGate(next: CompletableDeferred<Unit>) { gate = next }
    fun openGate() { gate?.complete(Unit) }
    private val flow = MutableStateFlow<Set<Username>>(emptySet())
    override val blockedUsernames: StateFlow<Set<Username>> = flow
    override suspend fun load() = Unit
    override suspend fun block(username: Username) {
        gate?.await()
        flow.value = flow.value + username
    }
    override suspend fun unblock(username: Username) {
        gate?.await()
        flow.value = flow.value - username
    }
}

private class GatedMutedTopicsStore(
    initial: Set<TopicId> = emptySet(),
    private val gate: CompletableDeferred<Unit>? = null,
) : MutedTopicsStore {
    var muted: Set<TopicId> = initial
        private set
    override suspend fun load(): Set<TopicId> = muted
    override suspend fun save(mutedTopicIds: Set<TopicId>) { muted = mutedTopicIds }
    override suspend fun mutate(transform: (Set<TopicId>) -> Set<TopicId>): Set<TopicId> {
        gate?.await()
        muted = transform(muted)
        return muted
    }
}

private fun TestScope.appScope(errors: MutableList<Throwable> = mutableListOf()) =
    CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler) + CoroutineExceptionHandler { _, e -> errors += e })

class ModerationViewModelTest {
    @Test
    fun `block adds the user and unblock removes the user`() = runTest {
        val store = GatedBlockedUsersStore()
        val vm = ModerationViewModel(appScope(), blockedUsersStore = store)

        vm.block(Username("yarnie"))
        advanceUntilIdle()
        assertEquals(setOf(Username("yarnie")), store.blockedUsernames.value)

        vm.unblock(Username("yarnie"))
        advanceUntilIdle()
        assertEquals(emptySet(), store.blockedUsernames.value)
    }

    @Test
    fun `block completes after the caller scope is cancelled`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedBlockedUsersStore(gate)
        val scope = appScope()
        val vm = ModerationViewModel(scope, blockedUsersStore = store)

        vm.block(Username("yarnie"))
        runCurrent() // the write has started and waits at the gate
        scope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(setOf(Username("yarnie")), store.blockedUsernames.value)
    }

    @Test
    fun `unblock completes after the caller scope is cancelled`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedBlockedUsersStore(gate)
        val scope = appScope()
        val vm = ModerationViewModel(scope, blockedUsersStore = store)
        gate.complete(Unit)
        vm.block(Username("yarnie"))
        advanceUntilIdle()
        assertEquals(setOf(Username("yarnie")), store.blockedUsernames.value)

        store.useGate(CompletableDeferred())
        vm.unblock(Username("yarnie"))
        runCurrent()
        scope.cancel()
        store.openGate()
        advanceUntilIdle()

        assertEquals(emptySet(), store.blockedUsernames.value)
    }

    @Test
    fun `block without a store does nothing`() = runTest {
        val vm = ModerationViewModel(appScope())
        vm.block(Username("yarnie"))
        vm.unblock(Username("yarnie"))
        vm.setMuted(TopicId(1L), true)
        advanceUntilIdle()
        assertEquals(emptySet(), vm.mutedTopicIds.value)
    }

    @Test
    fun `loadMuted publishes the stored set`() = runTest {
        val vm = ModerationViewModel(appScope(), mutedTopicsStore = GatedMutedTopicsStore(setOf(TopicId(5L), TopicId(6L))))
        vm.loadMuted()
        assertEquals(setOf(TopicId(5L), TopicId(6L)), vm.mutedTopicIds.value)
    }

    @Test
    fun `setMuted updates the flow before the store write lands`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedMutedTopicsStore(gate = gate)
        val vm = ModerationViewModel(appScope(), mutedTopicsStore = store)

        vm.setMuted(TopicId(7L), true)
        assertEquals(setOf(TopicId(7L)), vm.mutedTopicIds.value)
        runCurrent()
        assertEquals(emptySet(), store.muted)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(setOf(TopicId(7L)), store.muted)
    }

    @Test
    fun `setMuted false removes the topic`() = runTest {
        val store = GatedMutedTopicsStore(setOf(TopicId(7L), TopicId(8L)))
        val vm = ModerationViewModel(appScope(), mutedTopicsStore = store)
        vm.loadMuted()

        vm.setMuted(TopicId(7L), false)
        advanceUntilIdle()

        assertEquals(setOf(TopicId(8L)), vm.mutedTopicIds.value)
        assertEquals(setOf(TopicId(8L)), store.muted)
    }

    @Test
    fun `setMuted completes after the caller scope is cancelled`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedMutedTopicsStore(gate = gate)
        val scope = appScope()
        val vm = ModerationViewModel(scope, mutedTopicsStore = store)

        vm.setMuted(TopicId(7L), true)
        runCurrent()
        scope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(setOf(TopicId(7L)), store.muted)
    }

    @Test
    fun `a failed block is reported to the scope and the next write still runs`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedBlockedUsersStore(gate)
        val errors = mutableListOf<Throwable>()
        val vm = ModerationViewModel(appScope(errors), blockedUsersStore = store)

        vm.block(Username("yarnie"))
        runCurrent()
        gate.completeExceptionally(IllegalStateException("disk full"))
        advanceUntilIdle()
        assertEquals(listOf("disk full"), errors.map { it.message })
        assertEquals(emptySet(), store.blockedUsernames.value)

        store.useGate(CompletableDeferred<Unit>().also { it.complete(Unit) })
        vm.block(Username("knitter"))
        advanceUntilIdle()
        assertEquals(setOf(Username("knitter")), store.blockedUsernames.value)
    }

    @Test
    fun `a failed unblock is reported to the scope`() = runTest {
        val store = GatedBlockedUsersStore()
        val errors = mutableListOf<Throwable>()
        val vm = ModerationViewModel(appScope(errors), blockedUsersStore = store)
        vm.block(Username("yarnie"))
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        store.useGate(gate)
        vm.unblock(Username("yarnie"))
        runCurrent()
        gate.completeExceptionally(IllegalStateException("disk full"))
        advanceUntilIdle()

        assertEquals(listOf("disk full"), errors.map { it.message })
        assertEquals(setOf(Username("yarnie")), store.blockedUsernames.value)
    }

    @Test
    fun `a failed mute write is reported to the scope`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = GatedMutedTopicsStore(gate = gate)
        val errors = mutableListOf<Throwable>()
        val vm = ModerationViewModel(appScope(errors), mutedTopicsStore = store)

        vm.setMuted(TopicId(7L), true)
        runCurrent()
        gate.completeExceptionally(IllegalStateException("disk full"))
        advanceUntilIdle()

        assertEquals(listOf("disk full"), errors.map { it.message })
        assertEquals(emptySet(), store.muted)
    }

    @Test
    fun `loadMuted without a store keeps the set empty`() = runTest {
        val vm = ModerationViewModel(appScope())
        vm.loadMuted()
        assertEquals(emptySet(), vm.mutedTopicIds.value)
    }
}
