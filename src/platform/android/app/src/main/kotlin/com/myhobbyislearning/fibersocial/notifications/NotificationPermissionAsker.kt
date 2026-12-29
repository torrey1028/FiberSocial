package com.myhobbyislearning.fibersocial.notifications

import kotlinx.coroutines.CompletableDeferred

/**
 * Turns the system permission dialog into a suspend call for the Join action of the chat
 * screen: [ask] shows the dialog through [show] and returns the user's answer, which the
 * activity passes in through [onResult]. One ask at a time.
 *
 * @param show Shows the dialog and returns whether it did (false when the activity is stopped).
 */
class NotificationPermissionAsker(private val show: () -> Boolean) {
    private var pending: CompletableDeferred<Boolean>? = null

    /** Shows the dialog and waits. False at once when an ask is pending or the dialog cannot show. */
    suspend fun ask(): Boolean {
        if (pending != null) return false
        val answer = CompletableDeferred<Boolean>()
        pending = answer
        if (!show()) {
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

    /** Ends a waiting ask with false, for an activity that is going away. */
    fun cancel() = onResult(false)
}
