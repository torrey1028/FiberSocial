package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Minimum gap between notification syncs that the iOS foreground hook starts.
 *
 * Fifteen minutes: a sync costs 1 + groups + saved events requests, so an app switch
 * must not repeat it. Yet a user who comes back after a coffee still gets fresh data.
 * It stays well under the hourly background cadence, so the foreground path is never stale.
 */
val DEFAULT_FOREGROUND_SYNC_INTERVAL: Duration = 15.minutes

/**
 * Decides whether a foreground activation should start a sync.
 *
 * The time of the last *successful* sync is kept in [store], so a relaunch does not
 * reset the window. Foreground, background-refresh and manual syncs all call
 * [recordSuccess]. A failed or cancelled sync records nothing, so the next foreground
 * tries again.
 */
class ForegroundSyncThrottle(
    private val store: KeyValueStore,
    private val minInterval: Duration = DEFAULT_FOREGROUND_SYNC_INTERVAL,
    private val clock: Clock = Clock.System,
) {
    /** True when no sync succeeded within [minInterval] before now. */
    suspend fun isDue(): Boolean {
        val last = store.getString(KEY)?.toLongOrNull() ?: return true
        val elapsedMs = clock.now().toEpochMilliseconds() - last
        // A negative gap means the clock moved back: sync rather than stay silent.
        return elapsedMs < 0 || elapsedMs >= minInterval.inWholeMilliseconds
    }

    /** Starts the window. Call it after a sync finished successfully. */
    suspend fun recordSuccess() {
        store.putString(KEY, clock.now().toEpochMilliseconds().toString())
    }

    private companion object {
        const val KEY = "last_successful_sync_ms"
    }
}
