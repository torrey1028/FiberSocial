package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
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
import kotlinx.serialization.json.Json

class NotificationSyncExecutionTest {

    private val now = Instant.parse("2026-07-03T12:00:00Z")

    private fun client() = HttpClient(inlineMockEngine { respondError(HttpStatusCode.InternalServerError) })

    // An account is signed in: without one, a cycle does nothing (see NotificationSyncRunner).
    private val files = mutableMapOf(
        StoreNames.ACCOUNT_SETTINGS to FakeKeyValueStore(mapOf("active_account" to "1", "migrated" to "1")),
    )

    private fun open(name: String) = files.getOrPut(name) { FakeKeyValueStore() }

    private fun storage() = NotificationSyncStorage(::open)

    private val allLegsOff = NotificationSettings(
        eventRemindersEnabled = false,
        newGroupEventsEnabled = false,
        topicRepliesEnabled = false,
        newMessagesEnabled = false,
        groupPostsEnabled = false,
    )

    private suspend fun allLegsOffStorage(): NotificationSyncStorage {
        KeyValueNotificationSettingsStore(open(StoreNames.NOTIFICATION_SETTINGS)).save(allLegsOff)
        return NotificationSyncStorage(::open)
    }

    /** Only the reminders leg is on, so a sync with no session cookie fails at once and no other leg runs. */
    private suspend fun remindersOnlyStorage(): NotificationSyncStorage {
        KeyValueNotificationSettingsStore(open(StoreNames.NOTIFICATION_SETTINGS)).save(allLegsOff.copy(eventRemindersEnabled = true))
        return NotificationSyncStorage(::open)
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
        // The cycle first asks who owns the token (account 1, the active one); the reminders
        // leg then fails at once for lack of a session cookie.
        val client = HttpClient(
            inlineMockEngine { request ->
                if (request.url.encodedPath.contains("current_user")) {
                    respond(
                        """{"user":{"id":1,"username":"yarnie"}}""",
                        HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()),
                    )
                } else {
                    respondError(HttpStatusCode.InternalServerError)
                }
            },
        ) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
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
    fun aSignOutWhileTheStateIsSavedAppliesNothing() = runTest {
        allLegsOffStorage()
        val client = HttpClient(
            inlineMockEngine {
                respond(
                    """{"user":{"id":1,"username":"yarnie"}}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            },
        ) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
        // The sign-out lands while the runner writes its state, after its own checks.
        val signingOutStorage = NotificationSyncStorage { name ->
            val inner = open(name)
            if (name != StoreNames.NOTIFICATION_STATE) {
                inner
            } else {
                object : KeyValueStore by inner {
                    override suspend fun putString(key: String, value: String) {
                        AccountSelection.endSession {}
                        inner.putString(key, value)
                    }
                }
            }
        }
        var applied = false
        val outcome = run(client, storage = signingOutStorage) { applied = true }

        assertEquals(NotificationSyncOutcome.NotLoggedIn, outcome)
        assertFalse(applied)
    }

    @Test
    fun aThrowingApplyIsFailed() = runTest {
        val client = client()
        val boom = IllegalStateException("boom")
        val outcome = run(client, storage = allLegsOffStorage()) {
            failWith(boom)
        }
        assertEquals(boom, assertIs<NotificationSyncOutcome.Failed>(outcome).cause)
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
