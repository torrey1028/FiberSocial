package com.myhobbyislearning.fibersocial.notifications

import kotlinx.coroutines.CompletableDeferred

/**
 * Turns the system permission dialog into a suspend call for the Join action of the chat
 * screen: [ask] shows the dialog through [show] and returns the user's answer, which the
 * activity passes in through [onResult]. One ask at a time.
 *
 * The asker outlives the activity (it lives on the view model), so a rotation while the dialog
 * is up does not end the ask: the new activity calls [attach] and its result callback
 * completes the waiter.
 */
class NotificationPermissionAsker {
    private var show: (() -> Boolean)? = null
    private var pending: CompletableDeferred<Boolean>? = null

    /**
     * Sets how the current activity shows the dialog: [show] returns whether it did (false
     * when the activity is stopped). A new activity replaces the one before it.
     */
    fun attach(show: () -> Boolean) {
        this.show = show
    }

    /**
     * Drops [show], the lambda the gone activity attached, so that activity is not kept alive. A
     * newer activity's lambda stays: the new activity attaches in `onCreate` before the old one's
     * `onDestroy` runs when a rotation recreates it. A waiting ask stays.
     */
    fun detach(show: () -> Boolean) {
        if (this.show === show) this.show = null
    }

    /** Shows the dialog and waits. False at once when an ask is pending or the dialog cannot show. */
    suspend fun ask(): Boolean {
        if (pending != null) return false
        val answer = CompletableDeferred<Boolean>()
        pending = answer
        if (show?.invoke() != true) {
            pending = null
            return false
        }
        return try {
            answer.await()
        } finally {
            if (pending === answer) pending = null
        }
    }

    /** The dialog's answer. Nothing happens when no ask waits (the first-launch ask has no waiter). */
    fun onResult(granted: Boolean) {
        pending?.complete(granted)
        pending = null
    }

    /** Ends a waiting ask with false, for an activity that is finishing and not recreated. */
    fun cancel() = onResult(false)
}
