package com.myhobbyislearning.fibersocial

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.notifications.BootReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.debug.DIAG_LOG_FILE_NAME
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.debug.DiagFileLog
import com.myhobbyislearning.fibersocial.net.SessionCookieCache
import com.myhobbyislearning.fibersocial.net.isRavelryHost
import com.myhobbyislearning.fibersocial.net.mergeCookieHeader
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.FileDiagStore
import com.myhobbyislearning.fibersocial.storage.encryptedKeyValueStore
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.File

/**
 * Provides the app-wide Coil [ImageLoader].
 *
 * Ravelry-hosted post photos (`www.ravelry.com/attached/...`, `/forum-images/...`) are
 * login-gated: an unauthenticated request 302s to the login page instead of the image
 * (issue #102). The default loader has no Ravelry session, so those images never loaded.
 * This loader attaches the `www.ravelry.com` session cookie captured during WebView
 * OAuth login (the same cookie the group-membership scraper uses) to ravelry.com
 * requests, so gated post photos resolve like they do on the website.
 */
class FiberSocialApplication : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        // WorkManager can start the process with no Activity (EventSyncWorker). Set the debug
        // gate here so background logs work in debug builds. It fails closed if it is missed.
        DebugFlags.initDebugBuild(BuildConfig.DEBUG)
        DebugFlags.initPerfLogging(BuildConfig.PERF_BUILD)
        // A debug build copies its log lines to a file in the cache directory (debug only).
        DiagFileLog.install(FileDiagStore(File(cacheDir, DIAG_LOG_FILE_NAME)))
        // A revoke of the exact-alarm permission cancels the exact alarms and sends no broadcast.
        // Arm the reminders again at every start, from the persisted state; this is idempotent.
        CoroutineScope(Dispatchers.IO).launch {
            try {
                BootReceiver.rescheduleFromState(this@FiberSocialApplication)
            } catch (e: Exception) {
                AppLog.error("re-arming reminders at start failed", e)
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // Deferred to first use: opening the encrypted store (it may run the one-time migration) isn't free, and the
        // cookie lambda runs on OkHttp dispatcher threads, not the main thread.
        val tokenStorage by lazy { KeyValueTokenStorage(encryptedKeyValueStore(this, AUTH_PREFS_NAME)) }
        return ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(callFactory = {
                        OkHttpClient.Builder()
                            // Network (not application) interceptor: it runs per redirect hop,
                            // so the cookie goes to ravelry.com hosts only and is never carried
                            // onto the public image CDN a gated URL redirects to.
                            .addNetworkInterceptor(
                                RavelrySessionCookieInterceptor { tokenStorage.load()?.sessionCookie },
                            )
                            .build()
                    }),
                )
            }
            .build()
    }
}

/**
 * Adds the Ravelry session cookie to requests aimed at ravelry.com hosts. [sessionCookie]
 * is read through a [SessionCookieCache], so a burst of image requests costs one token read.
 */
private class RavelrySessionCookieInterceptor(
    sessionCookie: suspend () -> String?,
) : Interceptor {
    private val cookieCache = SessionCookieCache(load = sessionCookie)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!isRavelryHost(request.url.host)) return chain.proceed(request)
        val cookie = runBlocking { cookieCache.get() } ?: return chain.proceed(request)
        // No CookieJar is configured on this client, so there's no other Cookie source
        // today — but merge rather than clobber if one's ever added later.
        val merged = mergeCookieHeader(request.header("Cookie"), cookie) ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Cookie", merged).build())
    }
}
