package com.myhobbyislearning.fibersocial.ui

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.NSHTTPCookieStorage
import platform.WebKit.WKWebsiteDataStore

actual suspend fun clearWebSessionData() {
    val store = WKWebsiteDataStore.defaultDataStore()
    suspendCancellableCoroutine { continuation ->
        store.removeDataOfTypes(
            WKWebsiteDataStore.allWebsiteDataTypes(),
            modifiedSince = NSDate.dateWithTimeIntervalSince1970(0.0),
        ) { continuation.resume(Unit) }
    }
    // The shared jar of URLSession, in case a request of the app stored a cookie there.
    val shared = NSHTTPCookieStorage.sharedHTTPCookieStorage
    shared.cookies?.forEach { cookie -> shared.deleteCookie(cookie as platform.Foundation.NSHTTPCookie) }
}
