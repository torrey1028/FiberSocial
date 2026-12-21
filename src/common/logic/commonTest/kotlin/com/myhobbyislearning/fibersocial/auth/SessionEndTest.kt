package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * The apps call [SessionEnd] from both ways to end a session. These tests run the two
 * entry points that `MainActivity` and `MainViewController` call.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SessionEndTest {

    private class Fixture(
        failReset: Boolean = false,
        withStore: Boolean = false,
        scopedStores: List<AccountScopedStore> = emptyList(),
    ) {
        val calls = mutableListOf<String>()
        val tokenStorage = FakeTokenStorage().apply {
            seedToken(AuthToken("access", "refresh", Long.MAX_VALUE, "sess=1"))
        }
        private val stateStore = KeyValueNotificationStateStore(FakeKeyValueStore())
        private val platform = object : SessionPlatform {
            override suspend fun cancelBackgroundSync() { calls += "cancelBackgroundSync" }
            override suspend fun cancelReminders(reminders: List<ScheduledReminder>) { calls += "cancelReminders" }
            override suspend fun clearDeliveredNotifications() { calls += "clearDeliveredNotifications" }
            override suspend fun clearWebSession() {
                calls += "clearWebSession"
                if (failReset) error("simulated failure")
            }
        }
        val resetter = SessionResetter(
            authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), tokenStorage),
            viewModels = listOf(object : SessionScoped {
                override fun resetSession() { calls += "viewModel" }
            }),
            accountStores = if (withStore) {
                listOf(object : AccountDataStore {
                    override suspend fun clearAccountData() { calls += "accountStore" }
                })
            } else {
                emptyList()
            },
            accountScopedStores = scopedStores,
            notificationState = stateStore,
            platform = platform,
            clearApiCache = { calls += "apiCache" },
        )
    }

    @Test
    fun `the session expiry and the explicit logout run the same sign out and then update the UI`() =
        runTest(UnconfinedTestDispatcher()) {
            val expiry = Fixture()
            val explicit = Fixture()
            val ui = mutableListOf<String>()

            SessionEnd(expiry.resetter, this).onSessionExpired(
                showLogin = { ui += "showLogin: reset ran=${expiry.calls.isNotEmpty()}" },
                logout = { ui += "logout" },
            )
            SessionEnd(explicit.resetter, this).onExplicitLogout { ui += "logout" }

            assertEquals(expiry.calls, explicit.calls)
            assertEquals(true, "clearWebSession" in explicit.calls)
            assertNull(expiry.tokenStorage.load())
            assertNull(explicit.tokenStorage.load())
            assertEquals(listOf("showLogin: reset ran=true", "logout", "logout"), ui)
        }

    @Test
    fun `sign out keeps the settings and sign out and erase deletes them`() =
        runTest(UnconfinedTestDispatcher()) {
            val keep = Fixture(withStore = true)
            val erase = Fixture(withStore = true)
            var keepDone = false
            var eraseDone = false

            assertEquals(true, SessionEnd(keep.resetter, this).end { keepDone = true })
            assertEquals(true, SessionEnd(erase.resetter, this).onEraseLogout { eraseDone = true })

            assertEquals(true, keepDone)
            assertEquals(true, eraseDone)
            assertNull(keep.tokenStorage.load())
            assertNull(erase.tokenStorage.load())
            assertEquals(
                listOf("cancelBackgroundSync", "viewModel", "cancelReminders", "clearDeliveredNotifications", "apiCache", "clearWebSession"),
                keep.calls,
            )
            assertEquals(false, "accountStore" in keep.calls)
            assertEquals(true, "accountStore" in erase.calls)
        }

    @Test
    fun `the forced sign out of issue 392 is the same sign out as the button`() =
        runTest(UnconfinedTestDispatcher()) {
            val forced = Fixture(withStore = true)
            val button = Fixture(withStore = true)
            val expired = Fixture(withStore = true)

            SessionEnd(forced.resetter, this).end {}
            SessionEnd(button.resetter, this).onExplicitLogout {}
            SessionEnd(expired.resetter, this).onSessionExpired(showLogin = {}, logout = {})

            assertEquals(button.calls, forced.calls)
            assertEquals(button.calls, expired.calls)
            assertEquals(false, "accountStore" in forced.calls)
        }

    @Test
    fun `after sign out another account does not see the blocked users and the same account gets them back`() =
        runTest(UnconfinedTestDispatcher()) {
            val blocked = KeyValueBlockedUsersStore(FakeKeyValueStore())
            blocked.selectAccount("alice")
            blocked.block(Username("spammer"))
            val f = Fixture(scopedStores = listOf(blocked))

            assertEquals(true, SessionEnd(f.resetter, this).end {})

            assertEquals(emptySet(), blocked.blockedUsernames.value)
            blocked.selectAccount("bob")
            assertEquals(emptySet(), blocked.blockedUsernames.value)
            blocked.selectAccount("alice")
            assertEquals(setOf(Username("spammer")), blocked.blockedUsernames.value)
        }

    @Test
    fun `the forced sign out reports that a running reset kept it from starting`() =
        runTest(UnconfinedTestDispatcher()) {
            lateinit var end: SessionEnd
            var started: Boolean? = null
            var afterLight = 0
            val resetter = SessionResetter(
                authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), FakeTokenStorage()),
                viewModels = listOf(object : SessionScoped {
                    override fun resetSession() { started = end.end { afterLight++ } }
                }),
                accountStores = emptyList(),
                notificationState = KeyValueNotificationStateStore(FakeKeyValueStore()),
                platform = object : SessionPlatform {
                    override suspend fun cancelBackgroundSync() {}
                    override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {}
                    override suspend fun clearDeliveredNotifications() {}
                    override suspend fun clearWebSession() {}
                },
                clearApiCache = {},
            )
            end = SessionEnd(resetter, this)

            end.end {}

            assertEquals(false, started)
            assertEquals(0, afterLight)
            assertEquals(true, end.end { afterLight++ })
            assertEquals(1, afterLight)
        }

    @Test
    fun `the UI is updated even when a reset step fails`() = runTest(UnconfinedTestDispatcher()) {
        val f = Fixture(failReset = true)
        var loggedOut = false

        SessionEnd(f.resetter, this).onExplicitLogout { loggedOut = true }

        assertEquals(true, loggedOut)
        assertNull(f.tokenStorage.load())
    }

    @Test
    fun `a second call while a reset runs is ignored`() = runTest(UnconfinedTestDispatcher()) {
        lateinit var end: SessionEnd
        var first = 0
        var second = 0
        val resetter = SessionResetter(
            authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), FakeTokenStorage()),
            // A request that fails because of the reset asks for the end of the session again.
            viewModels = listOf(object : SessionScoped {
                override fun resetSession() { end.end { second++ } }
            }),
            accountStores = emptyList(),
            notificationState = KeyValueNotificationStateStore(FakeKeyValueStore()),
            platform = object : SessionPlatform {
                override suspend fun cancelBackgroundSync() {}
                override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {}
                override suspend fun clearDeliveredNotifications() {}
                override suspend fun clearWebSession() {}
            },
            clearApiCache = {},
        )
        end = SessionEnd(resetter, this)

        end.end { first++ }

        assertEquals(1, first)
        assertEquals(0, second)
        // When the reset has ended, the next call works again.
        end.end { first++ }
        assertEquals(2, first)
    }
}
