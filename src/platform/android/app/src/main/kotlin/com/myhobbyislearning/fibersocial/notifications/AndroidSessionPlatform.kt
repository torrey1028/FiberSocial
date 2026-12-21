package com.myhobbyislearning.fibersocial.notifications

import android.app.NotificationManager
import android.content.Context
import com.myhobbyislearning.fibersocial.auth.SessionPlatform
import com.myhobbyislearning.fibersocial.ui.clearWebSessionData

/** The Android parts of a session reset: work, alarms, notifications and web cookies. */
class AndroidSessionPlatform(context: Context) : SessionPlatform {
    private val appContext = context.applicationContext

    override suspend fun cancelBackgroundSync() = EventSyncWorker.cancelAll(appContext)

    override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {
        val scheduler = ReminderScheduler(appContext)
        reminders.forEach { scheduler.cancel(it) }
    }

    override suspend fun clearDeliveredNotifications() {
        (appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll()
    }

    override suspend fun clearWebSession() = clearWebSessionData()
}
