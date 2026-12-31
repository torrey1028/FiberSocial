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
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 *   refresh is opportunistic. On a cold start it waits for the feed's first content
 *   ([onFeedContent]), so it does not compete with the feed's own load;
 * - `BGAppRefreshTask` when the OS grants a background slot;
 * - RSVP changes (saved-events leg only) and the debug panel's "Run sync now" (immediate).
 *
 * Every sync runs on one background thread, not the main thread: the Keychain reads, the
 * JSON decoding and the HTML parsing stay off it. One thread also keeps [inFlight] and the
 * cancel-then-start order free of races.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)
object NotificationSync {

    const val REFRESH_TASK_IDENTIFIER = "com.myhobbyislearning.fibersocial.refresh"

    @OptIn(ExperimentalCoroutinesApi::class)
    private val syncDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + syncDispatcher)

    // All three fields are read and written on the sync thread only. [inFlightIsFull] counts
    // only while [inFlight] is active (see [start]); [backgroundJob] is the sync of a granted
    // BGAppRefreshTask, which [inFlight] does not track.
    private var inFlight: Job? = null
    private var inFlightIsFull = false
    private var backgroundJob: Job? = null

    private val foregroundGate = ForegroundSyncGate { runOnceIfDue() }

    /** The app came to the foreground. Starts the due sync once the feed has content. */
    fun onForegrounded() = foregroundGate.activated()

    /** The feed left its loading state. Starts the sync that a cold-start activation held back. */
    fun onFeedContent() = foregroundGate.contentShown()

    /**
     * Runs one sync, cancelling any sync already in flight — same last-trigger-wins
     * rule as Android's unique-work REPLACE policy: rapid triggers (RSVP toggled on
     * then off) must not let a stale sync save last and resurrect reminders for a
     * withdrawn RSVP.
     */
    fun runOnce(onFinished: (Boolean) -> Unit = {}) = start(savedEventsOnly = false, onFinished)

    /**
     * Runs the saved-events leg alone, for a change of an RSVP: the reminders follow the
     * RSVPs, nothing else changed. It starts no throttle window, because it is not a full
     * sync. Cancels a sync in flight, like [runOnce].
     */
    fun runSavedEventsOnce() = start(savedEventsOnly = true) {}

    private fun start(savedEventsOnly: Boolean, onFinished: (Boolean) -> Unit) {
        // Launched on the sync thread, so the cancel and the new job never interleave.
        scope.launch {
            // A saved-events-only request must not replace a full sync in flight: the full
            // sync includes the saved-events leg, so it runs as a full sync again.
            // A finished or cancelled job no longer counts: it is not active.
            val fullInFlight = inFlightIsFull && inFlight?.isActive == true
            val savedEventsLegOnly = savedEventsOnly && !fullInFlight
            inFlight?.cancel()
            inFlightIsFull = !savedEventsLegOnly
            inFlight = launch {
                val ok = syncNow(savedEventsLegOnly)
                onFinished(ok)
            }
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

    /**
     * Stops the sync in flight and the sync of a background-refresh task that is running,
     * and withdraws the background-refresh request. Returns only after both cancelled syncs
     * have finished, so no tracked cycle can save state or schedule a reminder after this
     * call: the session reset awaits it before it clears the account. A cancel that was only
     * queued would let a cycle that is past its account check still write for the signed-out
     * account.
     *
     * Known property: a request that is already queued on the sync thread behind this call
     * (a foreground activation, an RSVP, a granted background task) can start a new cycle
     * before the session count is bumped. That cycle reads the stores of the signed-out
     * account until the reset clears them. This was so before the cancel was awaited.
     */
    suspend fun cancelAll() {
        BGTaskScheduler.sharedScheduler.cancelTaskRequestWithIdentifier(REFRESH_TASK_IDENTIFIER)
        withContext(syncDispatcher) {
            inFlight?.cancelAndJoin()
            inFlight = null
            inFlightIsFull = false
            backgroundJob?.cancelAndJoin()
            backgroundJob = null
        }
    }

    /**
     * One sync cycle; returns false on failure. Skips (successfully) when logged out. With
     * [savedEventsOnly] it runs the saved-events leg alone and leaves the throttle alone.
     *
     * [chatActivity] runs the chat leg for the joined room (chat-7g): only the background refresh
     * sets it. In the foreground the live socket delivers the lines, so a sync then would only
     * repeat them as "New activity". Behind [FeatureFlags.chatJoinEnabled], like the rest of chat.
     */
    private suspend fun syncNow(savedEventsOnly: Boolean = false, chatActivity: Boolean = false): Boolean {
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
            savedEventsOnly = savedEventsOnly,
        ) { plan ->
            apply(plan)
            // Only a full sync starts the throttle window (see recordIfComplete); a
            // saved-events-only one, a failed leg and a cancel do not.
            if (!savedEventsOnly) throttle(cyclePin).recordIfComplete(plan)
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
        // The task is completed once: by the sync (also when it is cancelled, by the expiration
        // handler or by [cancelAll]) or by the expiration handler, whichever comes first.
        val completed = AtomicInt(0)
        fun complete(ok: Boolean) {
            if (completed.compareAndSet(0, 1)) task.setTaskCompletedWithSuccess(ok)
        }
        val job = scope.launch {
            val self = currentCoroutineContext()[Job]
            backgroundJob = self
            var ok = false
            try {
                ok = syncNow(chatActivity = true)
            } finally {
                if (backgroundJob === self) backgroundJob = null
                complete(ok)
            }
        }
        task.expirationHandler = {
            AppLog.d("BGAppRefreshTask expired before the sync finished")
            job.cancel()
            complete(false)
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
