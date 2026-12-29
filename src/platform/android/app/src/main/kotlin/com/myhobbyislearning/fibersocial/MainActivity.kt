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
import kotlinx.coroutines.CompletableDeferred

class MainActivity : ComponentActivity() {

    private val authVm: AuthAndroidViewModel by viewModels()
    private val feedVm: FeedAndroidViewModel by viewModels()

    private val host by lazy {
        AndroidAppHost(
            applicationContext,
            authVm,
            NotificationPermissionPrompt(
                applicationContext,
                launchForResult = ::askForNotificationPermission,
            ) {
                launchIfStarted(lifecycle) {
                    notificationPermissionRequest.launch(NotificationPermissionPrompt.PERMISSION)
                }
            },
        )
    }

    // The answer a Join is waiting for, or null. The first-launch ask has no waiter.
    private var permissionAnswer: CompletableDeferred<Boolean>? = null

    private val notificationPermissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionAnswer?.complete(granted)
            permissionAnswer = null
        }

    /** Shows the permission dialog for a Join and waits for the answer; false when it cannot show. */
    private suspend fun askForNotificationPermission(): Boolean {
        if (permissionAnswer != null) return false
        val answer = CompletableDeferred<Boolean>()
        permissionAnswer = answer
        val launched = launchIfStarted(lifecycle) {
            notificationPermissionRequest.launch(NotificationPermissionPrompt.PERMISSION)
        }
        if (!launched) {
            permissionAnswer = null
            return false
        }
        return answer.await()
    }

    override fun onDestroy() {
        // A Join that is still waiting must not wait for an activity that is gone.
        permissionAnswer?.complete(false)
        permissionAnswer = null
        super.onDestroy()
    }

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
        // Also fires on the cold-start resume and on config-change recreation; both are
        // harmless, since the consumer (drawer unread dots) cancels any in-flight refresh.
        ForegroundActivations.notifyForegrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Adopt the new intent so a later recreation doesn't resurrect the extras of
        // whatever intent originally launched the activity.
        setIntent(intent)
        host.setDeepLink(intent.toDeepLink())
    }
}
