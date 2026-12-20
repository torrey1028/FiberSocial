package com.myhobbyislearning.fibersocial.settings

import androidx.compose.runtime.Composable

/**
 * Whether the app may set exact alarms for event reminders, and how to let the user change that.
 *
 * @property blocked True when exact alarms are not allowed, so reminders may arrive late.
 *   Always false where the platform has no such permission.
 * @property openSettings Opens the system page where the user allows exact alarms for the app.
 */
class ExactAlarmAccess(val blocked: Boolean, val openSettings: () -> Unit) {
    companion object {
        /** The state on a platform without the permission: nothing to show. */
        val Allowed = ExactAlarmAccess(blocked = false, openSettings = {})
    }
}

/**
 * The current [ExactAlarmAccess]. It is read again each time the screen resumes, because the
 * user comes back from the system page after a change.
 */
@Composable
internal expect fun rememberExactAlarmAccess(): ExactAlarmAccess
