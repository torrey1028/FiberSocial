package com.myhobbyislearning.fibersocial.notifications

/**
 * Holds the foreground-activation sync back until the feed has shown its first content.
 *
 * A cold start activates the app before the feed has loaded. A sync started then competes
 * with the feed's own requests and the main thread. So [activated] starts the sync at once
 * only after [contentShown]; before that it remembers the activation, and [contentShown]
 * starts the sync, once. [start] decides by itself whether a sync is due (the throttle).
 *
 * The hold applies once per process. After the first [contentShown] the gate stays open:
 * a sign-out and a new sign-in do not close it, so a later activation starts the sync at once,
 * before the new account's feed has content.
 *
 * Not thread-safe: call every method from one thread (the iOS main thread).
 */
class ForegroundSyncGate(private val start: () -> Unit) {
    private var contentReady = false
    private var activationWaiting = false

    /** The app came to the foreground. */
    fun activated() {
        if (contentReady) {
            start()
        } else {
            activationWaiting = true
        }
    }

    /** The feed left its loading state, with content or with an error. Safe to repeat. */
    fun contentShown() {
        contentReady = true
        if (activationWaiting) {
            activationWaiting = false
            start()
        }
    }
}
