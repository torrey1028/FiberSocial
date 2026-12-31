package com.myhobbyislearning.fibersocial

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.myhobbyislearning.fibersocial.app.App
import com.myhobbyislearning.fibersocial.app.ForegroundActivations
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.FeedAndroidViewModel
import com.myhobbyislearning.fibersocial.login.AuthAndroidViewModel
import com.myhobbyislearning.fibersocial.notifications.NotificationPermissionPrompt
import com.myhobbyislearning.fibersocial.notifications.SyncNotifier
import com.myhobbyislearning.fibersocial.notifications.launchIfStarted
import com.myhobbyislearning.fibersocial.notifications.toDeepLink

class MainActivity : ComponentActivity() {

    private val authVm: AuthAndroidViewModel by viewModels()
    private val feedVm: FeedAndroidViewModel by viewModels()

    private val host by lazy {
        AndroidAppHost(
            applicationContext,
            authVm,
            NotificationPermissionPrompt(
                applicationContext,
                launchForResult = feedVm.permissionAsker::ask,
            ) {
                launchIfStarted(lifecycle) {
                    notificationPermissionRequest.launch(NotificationPermissionPrompt.PERMISSION)
                }
            },
        )
    }

    // The lambda this activity attached, so onDestroy drops only its own (a newer activity's stays).
    private val showPermissionDialog: () -> Boolean = {
        launchIfStarted(lifecycle) {
            notificationPermissionRequest.launch(NotificationPermissionPrompt.PERMISSION)
        }
    }

    private val notificationPermissionRequest: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            feedVm.permissionAsker.onResult(granted)
        }

    override fun onDestroy() {
        feedVm.permissionAsker.detach(showPermissionDialog)
        // A rotation keeps a waiting Join: the new activity's callback answers it. Only an
        // activity that is going away for good ends the ask.
        if (isFinishing) feedVm.permissionAsker.cancel()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        feedVm.permissionAsker.attach(showPermissionDialog)
        // Before anything can log: DebugFlags defaults to "not a debug build", so a
        // missed call here fails closed (nothing sensitive logged) rather than open
        // (issue #395). Same signal that gates the debug panel below.
        DebugFlags.initDebugBuild(BuildConfig.DEBUG)
        DebugFlags.initPerfLogging(BuildConfig.PERF_BUILD)
        // targetSdk 35+ enforces edge-to-edge with no opt-out; this call makes that
        // consistent from minSdk 26 up, instead of only on 35+ devices. Per-screen
        // system-bar icon contrast is still handled dynamically in SystemBarStyle,
        // since it depends on the in-app theme choice, not just device config.
        enableEdgeToEdge()
        SyncNotifier(this).ensureChannels()
        // Only a genuinely new launch carries a fresh notification tap: on recreation
        // (rotation, process restore) the retained launch intent would replay a deep
        // link the user already consumed and dismissed.
        if (savedInstanceState == null) {
            host.setDeepLink(intent.toDeepLink())
        }
        setContent { App(host, feedVm.models) }
    }

    override fun onPause() {
        // Decided from the instance that goes away, not from the saved state of the new one: a
        // configuration change while the app is in the background also recreates the activity,
        // but that instance paused earlier without this flag, so the return still signals.
        pausedForRecreation = isChangingConfigurations
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        // FiberSocial is a single-Activity app, so this Activity resuming IS the process
        // coming to the foreground — enough to drive the shared activation signal without
        // adding androidx.lifecycle-process for ProcessLifecycleOwner (issue #350 part 1).
        // Also fires on the cold-start resume. It does not fire on the resume that follows a
        // recreation of a foreground activity (D19): the app never left the foreground, and the
        // signal would make the feed run the dots pass again (1 + groups requests) after every
        // rotation. A return after a process death or after a configuration change made in the
        // background does signal.
        if (pausedForRecreation) {
            pausedForRecreation = false
        } else {
            ForegroundActivations.notifyForegrounded()
        }
    }

    private companion object {
        // Process-level: the recreated instance reads what the old one set in onPause.
        var pausedForRecreation = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Adopt the new intent so a later recreation doesn't resurrect the extras of
        // whatever intent originally launched the activity.
        setIntent(intent)
        host.setDeepLink(intent.toDeepLink())
    }
}
