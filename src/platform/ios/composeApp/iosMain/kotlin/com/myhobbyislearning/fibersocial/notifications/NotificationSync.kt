package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.app.ravelryClientId
import com.myhobbyislearning.fibersocial.app.ravelryClientSecret
import com.myhobbyislearning.fibersocial.auth.AccountPin
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.storage.AUTH_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.KeychainKeyValueStore
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_SETTINGS_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_STATE_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.NsUserDefaultsKeyValueStore
import kotlin.time.Clock
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import platform.BackgroundTasks.BGAppRefreshTask
import platform.BackgroundTasks.BGAppRefreshTaskRequest
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.dateWithTimeIntervalSinceNow

/**
 * iOS event-notification sync: the counterpart of Android's `EventSyncWorker`.
 *
 * One sync cycle scrapes, plans, persists, then applies the [NotificationSyncPlan] through
 * [IosSyncNotifier]. Triggers:
 * - foreground activation (registered in AppSetup), at most once per
 *   [DEFAULT_FOREGROUND_SYNC_INTERVAL] — the primary path, since iOS background
 *   refresh is opportunistic;
 * - `BGAppRefreshTask` when the OS grants a background slot;
 * - RSVP changes and the debug panel's "Run sync now" (immediate).
 */
@OptIn(ExperimentalForeignApi::class)
object NotificationSync {

    const val REFRESH_TASK_IDENTIFIER = "com.myhobbyislearning.fibersocial.refresh"

    private val scope: CoroutineScope = MainScope()
    private var inFlight: Job? = null

    /**
     * Runs one sync, cancelling any sync already in flight — same last-trigger-wins
     * rule as Android's unique-work REPLACE policy: rapid triggers (RSVP toggled on
     * then off) must not let a stale sync save last and resurrect reminders for a
     * withdrawn RSVP.
     */
    fun runOnce(onFinished: (Boolean) -> Unit = {}) {
        inFlight?.cancel()
        inFlight = scope.launch {
            val ok = syncNow()
            onFinished(ok)
        }
    }

    /**
     * Foreground-activation entry: runs a sync only when none succeeded within
     * [DEFAULT_FOREGROUND_SYNC_INTERVAL]. Skipping starts nothing and cancels nothing.
     */
    fun runOnceIfDue() {
        scope.launch {
            if (throttle(null).isDue()) runOnce() else AppLog.d("NotificationSync skipped — synced recently")
        }
    }

    // With a [pin] (a running cycle), the throttle belongs to the account of the cycle.
    private fun throttle(pin: AccountPin?) =
        ForegroundSyncThrottle(
            AccountSettings(::NsUserDefaultsKeyValueStore).let {
                if (pin == null) it.keyed(NOTIFICATION_STATE_STORE_NAME) else it.keyed(NOTIFICATION_STATE_STORE_NAME, pin)
            },
        )

    /** Stops the sync in flight and withdraws the background-refresh request. */
    fun cancelAll() {
        inFlight?.cancel()
        inFlight = null
        BGTaskScheduler.sharedScheduler.cancelTaskRequestWithIdentifier(REFRESH_TASK_IDENTIFIER)
    }

    /**
     * One sync cycle; returns false on failure. Skips (successfully) when logged out.
     *
     * [chatActivity] runs the chat leg for the joined room (chat-7g): only the background refresh
     * sets it. In the foreground the live socket delivers the lines, so a sync then would only
     * repeat them as "New activity". Behind [FeatureFlags.chatJoinEnabled], like the rest of chat.
     */
    private suspend fun syncNow(chatActivity: Boolean = false): Boolean {
        AppLog.d("NotificationSync starting")
        var cyclePin: AccountPin? = null
        val outcome = runNotificationSync(
            tokenStorage = KeyValueTokenStorage(KeychainKeyValueStore(AUTH_STORE_NAME)),
            clientId = ravelryClientId(),
            clientSecret = ravelryClientSecret(),
            storage = {
                NotificationSyncStorage(::NsUserDefaultsKeyValueStore).also { cyclePin = it.pin }
            },
            messagesEnabled = FeatureFlags.messagesEnabled,
            chatActivityEnabled = chatActivity && FeatureFlags.chatJoinEnabled,
            now = Clock.System.now(),
            timeZone = TimeZone.currentSystemDefault(),
        ) { plan ->
            apply(plan)
            // Only a complete sync starts the throttle window; failed legs and cancels do not.
            throttle(cyclePin).recordIfComplete(plan)
        }
        return when (outcome) {
            NotificationSyncOutcome.NotLoggedIn -> {
                AppLog.d("NotificationSync skipping — not logged in")
                true
            }
            // Re-login needs the WebView; syncs resume after the user next signs in.
            NotificationSyncOutcome.SessionExpired -> {
                AppLog.d("NotificationSync skipping — session expired")
                true
            }
            is NotificationSyncOutcome.Synced -> true
            is NotificationSyncOutcome.Failed -> {
                AppLog.error("NotificationSync failed", outcome.cause)
                false
            }
        }
    }

    private fun apply(plan: NotificationSyncPlan) {
        val notifier = IosSyncNotifier()
        plan.newEventNotifications.forEach { notifier.showNewEvent(it) }
        plan.newReplyNotifications.forEach { notifier.showNewReplies(it) }
        // Gated by FeatureFlags.messagesEnabled (on in every build) — when off, a
        // notification that deep-links to a hidden destination would be a dead end.
        //
        // Whole batch, not forEach: the messages notifier collapses several messages in one
        // conversation into a single banner (see IosSyncNotifier.showNewMessages).
        if (FeatureFlags.messagesEnabled) notifier.showNewMessages(plan.newMessageNotifications)
        plan.newGroupPostsNotifications.forEach { notifier.showGroupPosts(it) }
        plan.newChatActivityNotifications.forEach { notifier.showChatActivity(it) }
        plan.remindersToCancel.forEach { notifier.cancelReminder(it) }
        // Re-arm every future reminder (see remindersToArm); re-adding an identical pending
        // request is idempotent.
        plan.remindersToArm(Clock.System.now().toEpochMilliseconds()).forEach { notifier.scheduleReminder(it) }
    }

    /**
     * Registers the background-refresh handler. MUST be called before the app
     * finishes launching (the Swift AppDelegate does) — later registration throws.
     */
    fun registerBackgroundTask() {
        BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(
            identifier = REFRESH_TASK_IDENTIFIER,
            usingQueue = null,
        ) { task ->
            handleBackgroundRefresh(task as BGAppRefreshTask)
        }
    }

    private fun handleBackgroundRefresh(task: BGAppRefreshTask) {
        AppLog.d("BGAppRefreshTask granted")
        // The OS grants one launch per submitted request; ask for the next one first
        // so a crash mid-sync doesn't silently end all future background refreshes.
        scheduleBackgroundRefresh()
        val job = scope.launch {
            val ok = syncNow(chatActivity = true)
            task.setTaskCompletedWithSuccess(ok)
        }
        task.expirationHandler = {
            AppLog.d("BGAppRefreshTask expired before the sync finished")
            job.cancel()
            task.setTaskCompletedWithSuccess(false)
        }
    }

    /**
     * Submits the next background-refresh request, [cadence] hours out (the user's
     * qualitative cadence mapped to the same hour buckets as Android's WorkManager
     * interval). `earliestBeginDate` is a floor, not a schedule — iOS decides the
     * real cadence from usage patterns, which is why the setting's wording is
     * qualitative (issue #113).
     */
    fun scheduleBackgroundRefresh(cadence: PollCadence? = null) {
        scope.launch {
            val effective = cadence
                ?: KeyValueNotificationSettingsStore(NsUserDefaultsKeyValueStore(NOTIFICATION_SETTINGS_STORE_NAME))
                    .load().effectivePollCadence
            val hours = effective.pollIntervalHours()
            val request = BGAppRefreshTaskRequest(identifier = REFRESH_TASK_IDENTIFIER).apply {
                earliestBeginDate = NSDate.dateWithTimeIntervalSinceNow(hours * 3600.0)
            }
            memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                val submitted = BGTaskScheduler.sharedScheduler.submitTaskRequest(request, error.ptr)
                if (submitted) {
                    AppLog.d("background refresh requested, earliest in ${hours}h ($effective)")
                } else {
                    // Expected on the simulator (unsupported) and when the user disabled
                    // Background App Refresh; foreground syncs still cover them.
                    AppLog.d("background refresh request failed: ${error.value?.localizedDescription}")
                }
            }
        }
    }
}
