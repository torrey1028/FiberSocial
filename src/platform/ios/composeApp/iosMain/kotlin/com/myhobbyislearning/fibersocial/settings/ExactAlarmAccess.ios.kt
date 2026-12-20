package com.myhobbyislearning.fibersocial.settings

import androidx.compose.runtime.Composable

// iOS schedules reminders as local notifications and has no exact-alarm permission.
@Composable
internal actual fun rememberExactAlarmAccess(): ExactAlarmAccess = ExactAlarmAccess.Allowed
