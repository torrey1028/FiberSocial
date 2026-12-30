package com.myhobbyislearning.fibersocial

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
            NotificationPermissionPrompt(applicationContext) {
                launchIfStarted(lifecycle) {
                    notificationPermissionRequest.launch(NotificationPermissionPrompt.PERMISSION)
                }
            },
        )
    }

    private val notificationPermissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        // A recreation (rotation, dark mode, font size) is not the app coming to the foreground:
        // its resume must not raise the activation signal (see onResume).
        skipNextForegroundSignal = savedInstanceState != null
        SyncNotifier(this).ensureChannels()
        // Only a genuinely new launch carries a fresh notification tap: on recreation
        // (rotation, process restore) the retained launch intent would replay a deep
        // link the user already consumed and dismissed.
        if (savedInstanceState == null) {
            host.setDeepLink(intent.toDeepLink())
        }
        setContent { App(host, feedVm.models) }
    }

    override fun onResume() {
        super.onResume()
        // FiberSocial is a single-Activity app, so this Activity resuming IS the process
        // coming to the foreground — enough to drive the shared activation signal without
        // adding androidx.lifecycle-process for ProcessLifecycleOwner (issue #350 part 1).
        // Also fires on the cold-start resume. It does not fire on the resume that follows a
        // recreation (D19): the app never left the foreground, and the signal would make the
        // feed run the dots pass again (1 + groups requests) after every rotation. After a
        // process death the new view model runs its first dots pass without a new tick.
        if (skipNextForegroundSignal) {
            skipNextForegroundSignal = false
        } else {
            ForegroundActivations.notifyForegrounded()
        }
    }

    private var skipNextForegroundSignal = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Adopt the new intent so a later recreation doesn't resurrect the extras of
        // whatever intent originally launched the activity.
        setIntent(intent)
        host.setDeepLink(intent.toDeepLink())
    }
}
