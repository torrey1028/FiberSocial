package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.auth.AccountPin
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.groups.KeyValueGroupMapStore
import com.myhobbyislearning.fibersocial.groups.KeyValueGroupMembershipsStore
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.net.ravelryApiClient
import com.myhobbyislearning.fibersocial.net.ravelryAuthRepository
import com.myhobbyislearning.fibersocial.net.ravelryHttpClient
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import io.ktor.client.HttpClient
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.TimeZone

/**
 * The key-value stores one sync cycle reads and writes. Each platform supplies [open], which
 * opens a store by [com.myhobbyislearning.fibersocial.storage.StoreNames] name. The settings
 * of the signed-in account (state, muted topics, subscribed groups) are opened through
 * [accountSettings], so the sync sees only the settings of the active account.
 */
class NotificationSyncStorage(open: (name: String) -> KeyValueStore) {
    val accountSettings = AccountSettings(open)

    /** The account of this cycle's token. The runner sets it; [state] reads only this account. */
    val pin = AccountPin()

    /** Holds the notification state, the muted topics and the subscribed groups of the active account. */
    val state: KeyValueStore = accountSettings.keyed(StoreNames.NOTIFICATION_STATE, pin)
    val settings: KeyValueStore = open(StoreNames.NOTIFICATION_SETTINGS)
    val blockedUsers: KeyValueStore = open(StoreNames.BLOCKED_USERS)

    /** The saved group map. It is the same for every account. */
    val groupMap: KeyValueStore = open(StoreNames.GROUP_MAP)

    /** The saved permalinks of the pinned account's groups. */
    val groupMemberships: KeyValueStore = accountSettings.keyed(StoreNames.GROUP_MEMBERSHIPS, pin)
}

/** How one sync cycle ended; each platform maps it to its own result type. */
sealed interface NotificationSyncOutcome {
    /** No signed-in user, so nothing ran. */
    data object NotLoggedIn : NotificationSyncOutcome

    /** The session expired; syncs resume after the user next signs in (re-login needs the WebView). */
    data object SessionExpired : NotificationSyncOutcome

    /** The cycle ran and [apply] finished. */
    data class Synced(val plan: NotificationSyncPlan) : NotificationSyncOutcome

    /** The cycle threw; [cause] is the exception. */
    data class Failed(val cause: Exception) : NotificationSyncOutcome
}

/**
 * One whole sync cycle for both platforms: check the login, build the API client, run the
 * [NotificationSyncRunner], then hand the plan to [apply] (post notifications, arm
 * reminders). Closes the HTTP client at the end.
 *
 * [storage] is called only after the login check, inside the try.
 *
 * [chatActivityEnabled] switches on the chat leg for the joined room (chat-7g, the iOS background
 * refresh): it reads the room's group page and plans "New activity in #<group>".
 * With [savedEventsOnly] only the saved-events leg runs (see [NotificationSyncRunner.sync]).
 *
 * Cancellation propagates as a [CancellationException] and is never turned into an outcome.
 * [apply] runs after the runner has saved its state, so a crash inside it can drop a
 * notification but never duplicate one.
 */
suspend fun runNotificationSync(
    tokenStorage: TokenStorage,
    clientId: String,
    clientSecret: String,
    storage: () -> NotificationSyncStorage,
    messagesEnabled: Boolean,
    chatActivityEnabled: Boolean = false,
    now: Instant,
    timeZone: TimeZone,
    httpClient: HttpClient = ravelryHttpClient(),
    savedEventsOnly: Boolean = false,
    apply: suspend (NotificationSyncPlan) -> Unit,
): NotificationSyncOutcome = try {
    if (tokenStorage.load() == null) {
        NotificationSyncOutcome.NotLoggedIn
    } else {
        // Opened here, after the login check and inside the try: a logged out user never
        // touches the stores, and a store that fails to open is a Failed outcome.
        val stores = storage()
        val authRepository = ravelryAuthRepository(httpClient, tokenStorage, clientId, clientSecret)
        val runner = NotificationSyncRunner(
            ravelryApiClient(
                httpClient,
                tokenStorage,
                authRepository,
                groupMap = KeyValueGroupMapStore(stores.groupMap),
                groupMemberships = KeyValueGroupMembershipsStore(stores.groupMemberships),
            ),
            KeyValueNotificationStateStore(stores.state),
            KeyValueNotificationSettingsStore(stores.settings),
            KeyValueMutedTopicsStore(stores.state),
            KeyValueSubscribedGroupsStore(stores.state),
            KeyValueBlockedUsersStore(stores.blockedUsers),
            accountSettings = stores.accountSettings,
            accountPin = stores.pin,
            messagesEnabled = messagesEnabled,
            joinedChatsStore = if (chatActivityEnabled) KeyValueJoinedChatsStore(stores.state) else null,
            chatActivityEnabled = chatActivityEnabled,
        )
        val cycleGeneration = AccountSelection.generation
        val plan = runner.sync(now, timeZone, savedEventsOnly)
        // A sign-out after the runner saved its state: post nothing for the account that signed out.
        if (AccountSelection.generation != cycleGeneration) {
            NotificationSyncOutcome.NotLoggedIn
        } else {
            apply(plan)
            NotificationSyncOutcome.Synced(plan)
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (e: SessionExpiredException) {
    NotificationSyncOutcome.SessionExpired
} catch (e: Exception) {
    NotificationSyncOutcome.Failed(e)
} finally {
    httpClient.close()
}

/**
 * Every reminder still in the future, not just the plan's diff. State is saved before the
 * platform effects run, so a crash during them would otherwise lose the diffed alarms for
 * good: the next sync's diff already counts them as scheduled. Arming is idempotent.
 */
fun NotificationSyncPlan.remindersToArm(nowEpochMs: Long): List<ScheduledReminder> =
    newState.scheduledReminders.filter { it.fireAtEpochMs > nowEpochMs }
