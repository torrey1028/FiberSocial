package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.PerfLog
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.util.AttributeKey
import kotlin.time.TimeSource

private val startKey = AttributeKey<TimeSource.Monotonic.ValueTimeMark>("perfRequestStart")

/**
 * Logs one `perf http` line per request: method, host, path (user name removed, no query),
 * status and the time from sending the request to receiving its headers. Debug builds only,
 * through [AppLog.d]. It exists to count requests per scenario and to see which are slow.
 */
internal val RequestTimingPlugin = createClientPlugin("RequestTiming") {
    onRequest { request, _ -> request.attributes.put(startKey, TimeSource.Monotonic.markNow()) }
    onResponse { response ->
        val start = response.call.request.attributes.getOrNull(startKey) ?: return@onResponse
        val url = response.call.request.url
        AppLog.d(
            PerfLog.httpLine(
                host = url.host,
                method = response.call.request.method.value,
                path = redactedPath(url.encodedPath),
                status = response.status.value,
                millis = start.elapsedNow().inWholeMilliseconds,
            ),
        )
    }
}
