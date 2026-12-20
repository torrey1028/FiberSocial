package com.myhobbyislearning.fibersocial.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_STATE_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules pending reminders after a reboot or an app update — alarms aren't
 * guaranteed to survive either (a package replacement clears them outright on some
 * OEMs/versions), but the persisted [NotificationState] knows what should be scheduled.
 * Also runs when the user grants or revokes the exact-alarm permission, so reminders that
 * were set as inexact become exact (and the reverse).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in RESCHEDULE_ACTIONS) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // The state of the active account. After a sign-out no account is active, so
                // nothing is rescheduled.
                val accounts = AccountSettings { name -> plainKeyValueStore(context, name) }
                val store = KeyValueNotificationStateStore(accounts.keyed(NOTIFICATION_STATE_PREFS_NAME))
                val state = store.load() ?: return@launch
                val scheduler = ReminderScheduler(context)
                val now = System.currentTimeMillis()
                val future = state.scheduledReminders.filter { it.fireAtEpochMs > now }
                future.forEach { scheduler.schedule(it) }
                AppLog.d("BootReceiver rescheduled ${future.size} reminders")
            } catch (e: Exception) {
                // A scheduling failure must degrade to a missed reminder, not an
                // app crash on every boot while the state still holds the entry.
                AppLog.error("BootReceiver failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** The literal of `AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`, which lint flags below API 31. */
        const val EXACT_ALARM_PERMISSION_CHANGED = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        /**
         * Both trigger the same "reschedule from persisted state" logic below: a
         * reboot clears alarms unconditionally, and a package replacement clears
         * them on some OEMs/versions (not guaranteed, but not guaranteed *not* to).
         */
        private val RESCHEDULE_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            EXACT_ALARM_PERMISSION_CHANGED,
        )
    }
}
