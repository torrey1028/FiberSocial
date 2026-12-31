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
    /**
     * Shows the system dialog and waits for the answer (true: granted). It returns false at once
     * when the dialog cannot show (the activity is stopped) or the system does not ask again.
     * Only [requestAndAwait] uses it.
     */
    private val launchForResult: suspend () -> Boolean = { false },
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

    /** True when notifications may be posted: below Android 13 always, else the permission is granted. */
    fun isAllowed(): Boolean =
        sdkInt < 33 || appContext.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /**
     * For the Join action of the chat screen: true at once when [isAllowed], else shows the
     * system dialog and returns the answer. Unlike [requestIfNeeded] it asks whenever the
     * permission is missing, because the user has just chosen something that needs it. After a
     * refusal that the system remembers, the dialog does not show and the answer is false.
     */
    suspend fun requestAndAwait(): Boolean = isAllowed() || launchForResult()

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
