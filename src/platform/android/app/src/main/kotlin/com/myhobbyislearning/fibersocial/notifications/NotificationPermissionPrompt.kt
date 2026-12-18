package com.myhobbyislearning.fibersocial.notifications

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle

/**
 * Decides when the app asks for the notification permission on Android 13 and later.
 *
 * The host calls [requestIfNeeded] once the user has accepted the terms and is logged in.
 * It asks at most once per install: after a denial, the system's own "don't ask again"
 * rule applies and the app does not ask on later launches. It never asks when the
 * permission is already granted.
 *
 * [launch] shows the system dialog and returns whether it did. The "asked" flag is stored only
 * when it did, so a call made while the app is in the background does not use up the one ask.
 * The flag is stored at the launch and not in the result callback: until the result arrives, a
 * rotation runs [requestIfNeeded] again, and a flag that is still unset would show a second dialog.
 */
class NotificationPermissionPrompt(
    context: Context,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val launch: () -> Boolean,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun requestIfNeeded() {
        if (sdkInt < 33) return
        if (appContext.checkSelfPermission(PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (prefs.getBoolean(KEY_ASKED, false)) return
        if (launch()) prefs.edit(commit = true) { putBoolean(KEY_ASKED, true) }
    }

    companion object {
        /** The literal of `Manifest.permission.POST_NOTIFICATIONS`, which lint flags below API 33. */
        const val PERMISSION = "android.permission.POST_NOTIFICATIONS"
        private const val PREFS_NAME = "notification_permission"
        private const val KEY_ASKED = "asked"
    }
}

/**
 * Runs [launcher] only while [lifecycle] is at least STARTED, because a stopped activity cannot
 * show the system dialog. Returns whether it launched.
 */
fun launchIfStarted(lifecycle: Lifecycle, launcher: () -> Unit): Boolean {
    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
    launcher()
    return true
}
