package com.myhobbyislearning.fibersocial.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.myhobbyislearning.fibersocial.BuildConfig
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.encryptedKeyValueStore
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.TimeZone

/**
 * Periodic background sync for event, reply and group-posts notifications: scrapes the
 * user's groups and saved events, then applies the [NotificationSyncRunner]'s plan — posts
 * "new event", "new reply" and "new posts in a group" notifications and (re)schedules
 * reminder alarms.
 *
 * Do not rename this class: WorkManager stores the class name in each queued WorkSpec.
 */
class EventSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // WorkManager's start-up provider can run an overdue worker before Application.onCreate.
        // Seed the debug flag here too. The call is idempotent.
        DebugFlags.initDebugBuild(BuildConfig.DEBUG)
        DebugFlags.initPerfLogging(BuildConfig.PERF_BUILD)
        AppLog.d("EventSyncWorker starting (attempt $runAttemptCount)")
        // A CancellationException propagates: WorkManager stopped us (constraint lost,
        // timeout), and that must not be turned into a retry result.
        val outcome = try {
            runNotificationSync(
                tokenStorage = KeyValueTokenStorage(encryptedKeyValueStore(applicationContext, AUTH_PREFS_NAME)),
                clientId = BuildConfig.RAVELRY_CLIENT_ID,
                clientSecret = BuildConfig.RAVELRY_CLIENT_SECRET,
                storage = {
                    NotificationSyncStorage { name -> plainKeyValueStore(applicationContext, name) }
                },
                messagesEnabled = FeatureFlags.messagesEnabled,
                now = Clock.System.now(),
                timeZone = TimeZone.currentSystemDefault(),
                savedEventsOnly = inputData.getBoolean(KEY_SAVED_EVENTS_ONLY, false),
                apply = ::apply,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Opening a store can fail too (the migration or the Keystore failed), same as a failed sync.
            NotificationSyncOutcome.Failed(e)
        }
        return when (outcome) {
            NotificationSyncOutcome.NotLoggedIn -> {
                AppLog.d("EventSyncWorker skipping — not logged in")
                Result.success()
            }
            // Re-login needs the WebView; polls resume after the user next signs in.
            NotificationSyncOutcome.SessionExpired -> {
                AppLog.d("EventSyncWorker skipping — session expired")
                Result.success()
            }
            is NotificationSyncOutcome.Synced -> Result.success()
            is NotificationSyncOutcome.Failed -> {
                AppLog.error("EventSyncWorker failed", outcome.cause)
                if (runAttemptCount < 2) Result.retry() else Result.failure()
            }
        }
    }

    private fun apply(plan: NotificationSyncPlan) {
        val notifier = SyncNotifier(applicationContext).apply { ensureChannels() }
        plan.newEventNotifications.forEach { notifier.showNewEvent(it) }
        notifier.showNewReplies(plan.newReplyNotifications)
        // Gated by FeatureFlags.messagesEnabled (on in every build) — when off, a notification
        // that deep-links to a hidden destination would be a dead end.
        if (FeatureFlags.messagesEnabled) notifier.showNewMessages(plan.newMessageNotifications)
        notifier.showGroupPosts(plan.newGroupPostsNotifications)
        val scheduler = ReminderScheduler(applicationContext)
        plan.remindersToCancel.forEach { scheduler.cancel(it) }
        // Re-arm every future reminder (see remindersToArm); scheduling is idempotent
        // (same identity -> same PendingIntent).
        plan.remindersToArm(System.currentTimeMillis()).forEach { scheduler.schedule(it) }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "event_sync"
        private const val UNIQUE_ONCE_WORK_NAME = "event_sync_once"

        /** Input flag: run the saved-events leg alone (see [runSavedEventsOnce]). */
        internal const val KEY_SAVED_EVENTS_ONLY = "saved_events_only"

        /**
         * Registers (or re-registers, when [cadence] changed) the periodic sync.
         * UPDATE keeps the existing schedule's timing when nothing changed.
         */
        fun schedulePeriodic(context: Context, cadence: PollCadence) {
            val hours = cadence.pollIntervalHours()
            val request = PeriodicWorkRequestBuilder<EventSyncWorker>(
                hours.toLong(), TimeUnit.HOURS,
            )
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
            AppLog.d("EventSyncWorker scheduled every ${hours}h ($cadence)")
        }

        /** Cancels the periodic sync and any one-time sync, queued or running. */
        fun cancelAll(context: Context) {
            val manager = WorkManager.getInstance(context)
            manager.cancelUniqueWork(UNIQUE_WORK_NAME)
            manager.cancelUniqueWork(UNIQUE_ONCE_WORK_NAME)
        }

        /** Runs one sync immediately; used by the debug panel. */
        fun runOnce(context: Context) = enqueueOnce(context, savedEventsOnly = false)

        /**
         * Runs the saved-events leg alone, for a change of an RSVP: the reminders follow the
         * RSVPs, and no group, topic or message request is needed. Replaces a queued or
         * running one-time sync, like [runOnce].
         */
        fun runSavedEventsOnce(context: Context) = enqueueOnce(context, savedEventsOnly = true)

        private fun enqueueOnce(context: Context, savedEventsOnly: Boolean) {
            // Same network constraint as the periodic work: offline, an unconstrained
            // request would enter the retry path and keep rescheduling in the
            // background — surprising for a manual debug tap.
            // Unique + REPLACE: rapid triggers (e.g. RSVP toggled on then off) must not
            // race two concurrent syncs — the stale one could save last and resurrect
            // reminders for a withdrawn RSVP until the next poll. REPLACE cancels the
            // in-flight sync so the last trigger's view of the world wins.
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_ONCE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                onceRequest(savedEventsOnly),
            )
        }

        /** The one-time request: network constraint, and the leg mode as input data. */
        internal fun onceRequest(savedEventsOnly: Boolean) = OneTimeWorkRequestBuilder<EventSyncWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
            )
            .setInputData(workDataOf(KEY_SAVED_EVENTS_ONLY to savedEventsOnly))
            .build()
    }
}
