package com.myhobbyislearning.fibersocial.settings

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

@Composable
internal actual fun rememberExactAlarmAccess(): ExactAlarmAccess {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var blocked by remember { mutableStateOf(exactAlarmsBlocked(context)) }
    // The user changes the permission on a system page: read it again when the screen resumes.
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) blocked = exactAlarmsBlocked(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return remember(blocked, context) { ExactAlarmAccess(blocked) { openExactAlarmSettings(context) } }
}

/** The literal of `Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM`, which lint flags below API 31. */
internal const val ACTION_REQUEST_SCHEDULE_EXACT_ALARM = "android.settings.REQUEST_SCHEDULE_EXACT_ALARM"

/** True on Android 12 and later when the app may not set exact alarms. Older versions always may. */
internal fun exactAlarmsBlocked(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    return !alarmManager.canScheduleExactAlarms()
}

/** Opens the "Alarms & reminders" page of this app. Does nothing when the device has no such page. */
internal fun openExactAlarmSettings(context: Context) {
    val intent = Intent(ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No settings page on this device: the line stays and the reminders stay inexact.
    }
}
