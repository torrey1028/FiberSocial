package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.debug.PerfLog
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.util.AttributeKey
import kotlin.time.TimeSource

private val startKey = AttributeKey<TimeSource.Monotonic.ValueTimeMark>("perfRequestStart")

/**
 * Logs one `perf http` line per request: method, host, path (user, group and event names
 * removed, no query), status and the time from sending the request to receiving its headers.
 * Only where [AppLog.perf] prints (debug and perf builds); a release build does no work here.
 * A request that fails with no response is not counted. It exists to count requests per
 * scenario and to see which are slow.
 */
internal val RequestTimingPlugin = createClientPlugin("RequestTiming") {
    onRequest { request, _ ->
        if (DebugFlags.perfLoggingEnabled) request.attributes.put(startKey, TimeSource.Monotonic.markNow())
    }
    onResponse { response ->
        val start = response.call.request.attributes.getOrNull(startKey) ?: return@onResponse
        val url = response.call.request.url
        AppLog.perf(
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
