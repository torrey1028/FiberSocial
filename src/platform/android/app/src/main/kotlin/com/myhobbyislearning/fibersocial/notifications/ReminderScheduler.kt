package com.myhobbyislearning.fibersocial.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import com.myhobbyislearning.fibersocial.debug.AppLog

/**
 * Schedules event reminders as exact alarms when the app may, and as inexact ones when not.
 *
 * Uses `SCHEDULE_EXACT_ALARM` (declared in the manifest): the user can revoke it, and from
 * Android 14 it is off until the user grants it. A 15-minute warning is useless if it drifts
 * by the minutes that inexact alarms allow, so Settings points the user to the system page
 * while it is off. Alarms don't survive reboots; [BootReceiver] reschedules from the persisted
 * state, and also when the user grants the permission. A revoke sends no broadcast: the system
 * cancels the exact alarms and stops the process. The reminders are armed again (inexact) at the
 * next app start, or in the next periodic sync, whichever comes first.
 */
class ReminderScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun schedule(reminder: ScheduledReminder) {
        // SCHEDULE_EXACT_ALARM is revocable (and off by default from Android 14). When it is
        // not allowed, degrade to an inexact alarm instead of throwing SecurityException — a
        // drifting reminder beats a crashing sync (and a boot-time crash loop).
        val exactAllowed = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
        if (exactAllowed) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                reminder.fireAtEpochMs,
                pendingIntent(reminder),
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                reminder.fireAtEpochMs,
                pendingIntent(reminder),
            )
        }
        AppLog.d("ReminderScheduler scheduled ${reminder.kind} for ${reminder.eventPermalink} (exact=$exactAllowed)")
    }

    fun cancel(reminder: ScheduledReminder) {
        alarmManager.cancel(pendingIntent(reminder))
        AppLog.d("ReminderScheduler cancelled ${reminder.kind} for ${reminder.eventPermalink}")
    }

    /**
     * One PendingIntent per (event, kind, fireAt) — the same occurrence-aware identity
     * the planner diffs by: a recurring event lists one reminder pair per occurrence
     * under one permalink, and a (event, kind) code would collapse those to a single
     * alarm (and cancelling one occurrence would kill its siblings). Re-scheduling the
     * same reminder is idempotent; a move is a cancel+schedule pair from the planner.
     */
    private fun pendingIntent(reminder: ScheduledReminder): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            // Identity lives in the data URI, not just the requestCode hash:
            // Intent.filterEquals includes data, so two reminders whose Int hashes
            // collide still map to distinct PendingIntents (same hardening as the
            // notification tap intents in SyncNotifier).
            data = "fibersocial://reminder/${reminder.eventPermalink}/${reminder.kind.name}/${reminder.fireAtEpochMs}".toUri()
            putExtra(EXTRA_EVENT_PERMALINK, reminder.eventPermalink)
            putExtra(ReminderReceiver.EXTRA_EVENT_TITLE, reminder.eventTitle)
            putExtra(ReminderReceiver.EXTRA_REMINDER_KIND, reminder.kind.name)
        }
        return PendingIntent.getBroadcast(
            context,
            (reminder.eventPermalink + reminder.kind.name + reminder.fireAtEpochMs).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
