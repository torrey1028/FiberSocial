package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ForegroundSyncThrottleTest {
    private class FakeClock(var nowMs: Long = 1_000_000_000L) : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(nowMs)
    }

    private val clock = FakeClock()
    private val store = FakeKeyValueStore()
    private fun throttle() = ForegroundSyncThrottle(store, 15.minutes, clock)

    @Test
    fun `first call is due`() = runTest {
        assertTrue(throttle().isDue())
    }

    @Test
    fun `a call inside the interval is skipped`() = runTest {
        val t = throttle()
        t.recordSuccess()
        clock.nowMs += 14.minutes.inWholeMilliseconds
        assertFalse(t.isDue())
    }

    @Test
    fun `a call after the interval is due`() = runTest {
        val t = throttle()
        t.recordSuccess()
        clock.nowMs += 15.minutes.inWholeMilliseconds
        assertTrue(t.isDue())
    }

    private val emptyPlan = NotificationSyncPlan(
        newEventNotifications = emptyList(),
        remindersToSchedule = emptyList(),
        remindersToCancel = emptyList(),
        newState = NotificationState(),
    )

    @Test
    fun `a plan with failed legs does not start the window`() = runTest {
        val t = throttle()
        t.recordIfComplete(emptyPlan.copy(failedLegs = setOf(SyncLeg.SAVED_EVENTS)))
        assertTrue(t.isDue())
    }

    @Test
    fun `a plan whose only failures are per group legs starts the window`() = runTest {
        val t = throttle()
        t.recordIfComplete(emptyPlan.copy(failedLegs = setOf(SyncLeg.GROUP_EVENTS, SyncLeg.GROUP_POSTS)))
        assertFalse(t.isDue())
    }

    @Test
    fun `a per group failure next to another failed leg does not start the window`() = runTest {
        val t = throttle()
        t.recordIfComplete(emptyPlan.copy(failedLegs = setOf(SyncLeg.GROUP_EVENTS, SyncLeg.MY_TOPICS)))
        assertTrue(t.isDue())
    }

    @Test
    fun `a complete plan starts the window`() = runTest {
        val t = throttle()
        t.recordIfComplete(emptyPlan)
        assertFalse(t.isDue())
    }

    @Test
    fun `clearing the account data ends the window`() = runTest {
        val t = throttle()
        t.recordSuccess()
        t.clearAccountData()
        assertTrue(throttle().isDue())
    }

    @Test
    fun `the window survives a new instance`() = runTest {
        throttle().recordSuccess()
        assertFalse(throttle().isDue())
    }

    @Test
    fun `a clock that moved back is due`() = runTest {
        val t = throttle()
        t.recordSuccess()
        clock.nowMs -= 1.minutes.inWholeMilliseconds
        assertTrue(t.isDue())
    }

    @Test
    fun `corrupt stored value is due`() = runTest {
        store.putString(LAST_SUCCESS_KEY, "abc")
        assertTrue(throttle().isDue())
    }
}
