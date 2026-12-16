package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.SessionPlatform
import com.myhobbyislearning.fibersocial.ui.clearWebSessionData

/** The iOS parts of a session reset: background refresh, notifications and web cookies. */
class IosSessionPlatform : SessionPlatform {
    private val notifier = IosEventNotifier()

    override suspend fun cancelBackgroundSync() = EventSync.cancelAll()

    override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {
        reminders.forEach { notifier.cancelReminder(it) }
    }

    override suspend fun clearDeliveredNotifications() = notifier.removeAllNotifications()

    override suspend fun clearWebSession() = clearWebSessionData()
}
