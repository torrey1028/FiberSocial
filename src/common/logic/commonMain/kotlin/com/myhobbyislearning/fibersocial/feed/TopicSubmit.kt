package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The submit state machine that [NewTopicViewModel] and
 * [com.myhobbyislearning.fibersocial.feedback.FeedbackViewModel] share. The caller has
 * already set its own `Sending` state; this runs [request] and routes the outcome.
 *
 * - Success calls [onSuccess].
 * - A [SessionExpiredException] calls [onSessionExpired], then signals [expirySignal].
 * - A [ForbiddenException] calls [onForbidden]. When it is null, the exception is an
 *   ordinary failure and goes to [onError].
 * - Any other [Exception] calls [onError].
 *
 * Every outcome except cancellation is dropped when [isCurrent] is false, that is when an
 * account reset came after the send started. For a [SessionExpiredException] this also
 * drops the signal to [expirySignal], not only [onSessionExpired].
 */
internal fun <T> CoroutineScope.launchSubmit(
    expirySignal: SessionExpirySignal,
    isCurrent: () -> Boolean,
    request: suspend () -> T,
    onSuccess: (T) -> Unit,
    onSessionExpired: () -> Unit,
    onForbidden: (() -> Unit)? = null,
    onError: (Exception) -> Unit,
) {
    val expiryToken = expirySignal.token()
    launch {
        try {
            val result = request()
            if (!isCurrent()) return@launch
            onSuccess(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            if (!isCurrent()) return@launch
            onSessionExpired()
            expirySignal.signal(expiryToken)
        } catch (e: ForbiddenException) {
            if (!isCurrent()) return@launch
            if (onForbidden != null) onForbidden() else onError(e)
        } catch (e: Exception) {
            if (!isCurrent()) return@launch
            onError(e)
        }
    }
}
