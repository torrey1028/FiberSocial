package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.debug.DiagFileLog
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.NotificationPayload
import com.myhobbyislearning.fibersocial.notifications.NotificationSync
import com.myhobbyislearning.fibersocial.storage.FileDiagStore
import kotlin.experimental.ExperimentalNativeApi
import kotlinx.coroutines.flow.MutableStateFlow
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

/**
 * Destination from a tapped notification; consumed once by FeedScreen — the iOS analog
 * of MainActivity's `deepLink` intent-extra flow (issue #351).
 */
val deepLink = MutableStateFlow<DeepLink?>(null)

// The delegate property on UNUserNotificationCenter is weak; keep the strong ref here.
private val notificationDelegate = NotificationDelegate()

/**
 * One-time launch wiring, called from the Swift `AppDelegate` in
 * `application(_:didFinishLaunchingWithOptions:)` — the only point early enough to
 * register the BGTaskScheduler handler (later registration throws) and to have the
 * notification delegate in place for a cold-start notification tap.
 */
@OptIn(ExperimentalNativeApi::class)
fun onAppLaunch() {
    // A BGAppRefreshTask can launch the process with no scene, so MainViewController never
    // runs. Set the debug gate here, the earliest point. It fails closed if it is missed.
    DebugFlags.initDebugBuild(Platform.isDebugBinary)
    // A debug build copies its log lines to Library/Caches/fibersocial-diag.log (debug only).
    if (DebugFlags.debugToolsAvailable) DiagFileLog.install(FileDiagStore())
    NotificationSync.registerBackgroundTask()
    UNUserNotificationCenter.currentNotificationCenter().delegate = notificationDelegate

    val center = NSNotificationCenter.defaultCenter
    // Sync on foreground activation (throttled to once per 15 min; a cold start waits for
    // the feed's first content): with opportunistic
    // background refresh this is the delivery path a user actually experiences (docs/planning/iOSPort.md §5).
    center.addObserverForName(
        UIApplicationDidBecomeActiveNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _ ->
        NotificationSync.onForegrounded()
        // The joined chat room opens its socket while the app is in the foreground (chat-7f).
        AppForeground.set(true)
        // Same activation drives the drawer's unread dots (issue #350 part 1) — reuse
        // this observer rather than registering a second one for the same notification.
        ForegroundActivations.notifyForegrounded()
    }
    // Ask for the next background slot whenever we leave the foreground; each grant
    // consumes the request, and re-submitting keeps exactly one pending.
    center.addObserverForName(
        UIApplicationDidEnterBackgroundNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _ ->
        NotificationSync.scheduleBackgroundRefresh()
        // iOS keeps no socket in the background: the joined chat room closes its socket.
        AppForeground.set(false)
    }
}

private class NotificationDelegate : NSObject(), UNUserNotificationCenterDelegateProtocol {

    /** Notification tapped: surface its destination to the UI's deep-link flow. */
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        didReceiveNotificationResponse: UNNotificationResponse,
        withCompletionHandler: () -> Unit,
    ) {
        val userInfo = didReceiveNotificationResponse.notification.request.content.userInfo
        val link = NotificationPayload.toDeepLink(userInfo)
        AppLog.d("notification tapped, deep link = $link")
        if (link != null) deepLink.value = link
        withCompletionHandler()
    }

    /** Notifications arriving while the app is foregrounded still show as banners
     *  (Android posts them regardless of foreground state too). */
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) {
        withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionSound)
    }
}
