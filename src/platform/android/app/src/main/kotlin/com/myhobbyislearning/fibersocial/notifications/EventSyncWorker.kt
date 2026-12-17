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
import com.myhobbyislearning.fibersocial.BuildConfig
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.net.ravelryApiClient
import com.myhobbyislearning.fibersocial.net.ravelryAuthRepository
import com.myhobbyislearning.fibersocial.net.ravelryHttpClient
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.BLOCKED_USERS_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_SETTINGS_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_STATE_PREFS_NAME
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
 */
class EventSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        AppLog.d("EventSyncWorker starting (attempt $runAttemptCount)")
        val httpClient = ravelryHttpClient()
        return try {
            val tokenStorage = KeyValueTokenStorage(encryptedKeyValueStore(applicationContext, AUTH_PREFS_NAME))
            if (tokenStorage.load() == null) {
                AppLog.d("EventSyncWorker skipping — not logged in")
                return Result.success()
            }
            val authRepository = ravelryAuthRepository(
                httpClient = httpClient,
                tokenStorage = tokenStorage,
                clientId = BuildConfig.RAVELRY_CLIENT_ID,
                clientSecret = BuildConfig.RAVELRY_CLIENT_SECRET,
            )
            val apiClient = ravelryApiClient(httpClient, tokenStorage, authRepository)
            val runner = NotificationSyncRunner(
                apiClient,
                KeyValueNotificationStateStore(plainKeyValueStore(applicationContext, NOTIFICATION_STATE_PREFS_NAME)),
                KeyValueNotificationSettingsStore(plainKeyValueStore(applicationContext, NOTIFICATION_SETTINGS_PREFS_NAME)),
                KeyValueMutedTopicsStore(plainKeyValueStore(applicationContext, NOTIFICATION_STATE_PREFS_NAME)),
                KeyValueSubscribedGroupsStore(
                    plainKeyValueStore(applicationContext, NOTIFICATION_STATE_PREFS_NAME),
                ),
                KeyValueBlockedUsersStore(plainKeyValueStore(applicationContext, BLOCKED_USERS_PREFS_NAME)),
                messagesEnabled = FeatureFlags.messagesEnabled,
            )
            val plan = runner.sync(Clock.System.now(), TimeZone.currentSystemDefault())
            apply(plan)
            Result.success()
        } catch (e: CancellationException) {
            // WorkManager stopped us (constraint lost, timeout); cancellation must
            // propagate, not be converted into a retry result.
            throw e
        } catch (e: SessionExpiredException) {
            // Re-login needs the WebView; polls resume after the user next signs in.
            AppLog.d("EventSyncWorker skipping — session expired")
            Result.success()
        } catch (e: Exception) {
            AppLog.error("EventSyncWorker failed", e)
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } finally {
            httpClient.close()
        }
    }

    private fun apply(plan: NotificationSyncPlan) {
        val notifier = SyncNotifier(applicationContext).apply { ensureChannels() }
        plan.newEventNotifications.forEach { notifier.showNewEvent(it) }
        notifier.showNewReplies(plan.newReplyNotifications)
        // Messages is compile-time gated out of release builds (see FeatureFlags) — a
        // notification that deep-links to a hidden destination would be a dead end.
        if (FeatureFlags.messagesEnabled) notifier.showNewMessages(plan.newMessageNotifications)
        notifier.showGroupPosts(plan.newGroupPostsNotifications)
        val scheduler = ReminderScheduler(applicationContext)
        plan.remindersToCancel.forEach { scheduler.cancel(it) }
        // Re-arm everything still in the future, not just the plan's diff: state is
        // persisted before these effects run (so a crash can't duplicate a "new event"
        // announcement), which means a crash right here would otherwise lose the
        // diffed alarms forever — the next sync's diff already considers them
        // scheduled. Scheduling is idempotent (same identity -> same PendingIntent).
        val now = System.currentTimeMillis()
        plan.newState.scheduledReminders
            .filter { it.fireAtEpochMs > now }
            .forEach { scheduler.schedule(it) }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "event_sync"
        private const val UNIQUE_ONCE_WORK_NAME = "event_sync_once"

        /**
         * Registers (or re-registers, when [cadence] changed) the periodic sync.
         * UPDATE keeps the existing schedule's timing when nothing changed.
         */
        fun schedulePeriodic(context: Context, cadence: PollCadence) {
            val hours = cadence.workManagerPollIntervalHours()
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
        fun runOnce(context: Context) {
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
                OneTimeWorkRequestBuilder<EventSyncWorker>()
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                    )
                    .build(),
            )
        }
    }
}

/** Maps a qualitative cadence to the concrete `WorkManager` periodic interval it runs at. */
private fun PollCadence.workManagerPollIntervalHours(): Int = when (this) {
    PollCadence.HOURLY -> 1
    PollCadence.A_FEW_TIMES_A_DAY -> 6
    PollCadence.ONCE_A_DAY -> 24
}
