package com.myhobbyislearning.fibersocial.notifications

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit

/**
 * Decides when the app asks for the notification permission on Android 13 and later.
 *
 * The host calls [requestIfNeeded] once the user has accepted the terms and is logged in.
 * It asks at most once per install: after a denial, the system's own "don't ask again"
 * rule applies and the app does not ask on later launches. It never asks when the
 * permission is already granted. [launch] shows the system dialog.
 */
class NotificationPermissionPrompt(
    context: Context,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val launch: () -> Unit,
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
        prefs.edit { putBoolean(KEY_ASKED, true) }
        launch()
    }

    companion object {
        /** The literal of `Manifest.permission.POST_NOTIFICATIONS`, which lint flags below API 33. */
        const val PERMISSION = "android.permission.POST_NOTIFICATIONS"
        private const val PREFS_NAME = "notification_permission"
        private const val KEY_ASKED = "asked"
    }
}
