package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone

class NotificationSyncExecutionTest {

    private val now = Instant.parse("2026-07-03T12:00:00Z")

    private fun client() = HttpClient(MockEngine { respondError(HttpStatusCode.InternalServerError) })

    private fun storage() = NotificationSyncStorage(FakeKeyValueStore(), FakeKeyValueStore(), FakeKeyValueStore())

    private val allLegsOff = NotificationSettings(
        eventRemindersEnabled = false,
        newGroupEventsEnabled = false,
        topicRepliesEnabled = false,
        newMessagesEnabled = false,
        groupPostsEnabled = false,
    )

    private suspend fun allLegsOffStorage(): NotificationSyncStorage {
        val settings = FakeKeyValueStore()
        KeyValueNotificationSettingsStore(settings).save(allLegsOff)
        return NotificationSyncStorage(FakeKeyValueStore(), settings, FakeKeyValueStore())
    }

    /** Only the reminders leg is on, so a sync with no session cookie fails at once and no other leg runs. */
    private suspend fun remindersOnlyStorage(): NotificationSyncStorage {
        val settings = FakeKeyValueStore()
        KeyValueNotificationSettingsStore(settings).save(allLegsOff.copy(eventRemindersEnabled = true))
        return NotificationSyncStorage(FakeKeyValueStore(), settings, FakeKeyValueStore())
    }

    private suspend fun run(
        client: HttpClient,
        tokens: FakeFeedTokenStorage = FakeFeedTokenStorage(),
        storage: NotificationSyncStorage,
        apply: suspend (NotificationSyncPlan) -> Unit = {},
    ) = runNotificationSync(
        tokenStorage = tokens,
        clientId = "id",
        clientSecret = "secret",
        storage = { storage },
        messagesEnabled = false,
        now = now,
        timeZone = TimeZone.UTC,
        httpClient = client,
        apply = apply,
    )

    @Test
    fun noTokenMeansNotLoggedInWithoutApplyAndTheClientIsClosed() = runTest {
        val client = client()
        var applied = false
        var opened = false
        val outcome = runNotificationSync(
            tokenStorage = FakeFeedTokenStorage(initial = null),
            clientId = "id",
            clientSecret = "secret",
            storage = { opened = true; storage() },
            messagesEnabled = false,
            now = now,
            timeZone = TimeZone.UTC,
            httpClient = client,
            apply = { applied = true },
        )
        assertEquals(NotificationSyncOutcome.NotLoggedIn, outcome)
        assertFalse(applied)
        assertFalse(opened, "stores must not open before the login check")
        assertFalse(client.isActive)
    }

    @Test
    fun anExpiredSessionIsTheSessionExpiredOutcomeAndTheClientIsClosed() = runTest {
        val client = client()
        var applied = false
        val tokens = FakeFeedTokenStorage(AuthToken("a", "r", Long.MAX_VALUE, sessionCookie = null))
        val outcome = run(client, tokens, remindersOnlyStorage()) { applied = true }
        assertEquals(NotificationSyncOutcome.SessionExpired, outcome)
        assertFalse(applied)
        assertFalse(client.isActive)
    }

    @Test
    fun aSyncThatFinishesAppliesThePlanAndClosesTheClient() = runTest {
        val client = client()
        var applied: NotificationSyncPlan? = null
        val outcome = run(client, storage = allLegsOffStorage()) { applied = it }
        val synced = assertIs<NotificationSyncOutcome.Synced>(outcome)
        assertEquals(synced.plan, applied)
        assertFalse(client.isActive)
    }

    @Test
    fun aThrowingApplyIsFailedAndTheStepAfterItIsNotReached() = runTest {
        val client = client()
        var afterApply = false
        val boom = IllegalStateException("boom")
        val outcome = run(client, storage = allLegsOffStorage()) {
            failWith(boom)
            afterApply = true
        }
        assertEquals(boom, assertIs<NotificationSyncOutcome.Failed>(outcome).cause)
        assertFalse(afterApply)
        assertFalse(client.isActive)
    }

    @Test
    fun aFailingStorageFactoryIsFailed() = runTest {
        val client = client()
        val outcome = runNotificationSync(
            tokenStorage = FakeFeedTokenStorage(),
            clientId = "id",
            clientSecret = "secret",
            storage = { error("cannot open") },
            messagesEnabled = false,
            now = now,
            timeZone = TimeZone.UTC,
            httpClient = client,
            apply = {},
        )
        assertIs<NotificationSyncOutcome.Failed>(outcome)
        assertFalse(client.isActive)
    }

    @Test
    fun cancellationIsRethrownNotMappedAndTheClientIsClosed() = runTest {
        val client = client()
        assertFailsWith<CancellationException> {
            run(client, storage = allLegsOffStorage()) { throw CancellationException("stopped") }
        }
        assertFalse(client.isActive)
    }

    private fun failWith(e: Exception) {
        throw e
    }

    private fun planWith(vararg fireAt: Long) = NotificationSyncPlan(
        newEventNotifications = emptyList(),
        remindersToSchedule = emptyList(),
        remindersToCancel = emptyList(),
        newState = NotificationState(
            scheduledReminders = fireAt.map { ScheduledReminder("ev/$it", "T", it, ReminderKind.SOON) },
        ),
    )

    @Test
    fun remindersToArmExcludesAReminderThatFiresExactlyNow() {
        assertTrue(planWith(1_000).remindersToArm(1_000).isEmpty())
    }

    @Test
    fun remindersToArmKeepsOnlyFutureReminders() {
        val armed = planWith(999, 1_000, 1_001).remindersToArm(1_000)
        assertEquals(listOf(1_001L), armed.map { it.fireAtEpochMs })
    }
}
