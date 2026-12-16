package com.myhobbyislearning.fibersocial.feedback

import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Topic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Ravelry's topic-title length limit; the title is clamped to it as a backstop. */
private const val MAX_TITLE_LENGTH = 250

/** Prepended to every feedback topic's title so reports are recognizable in the group. */
private const val TITLE_PREFIX = "[App Feedback] "

/** State of an in-flight feedback submission. Mirrors [com.myhobbyislearning.fibersocial.feed.NewTopicState]. */
sealed class FeedbackState {
    /** No submission in flight. */
    object Idle : FeedbackState()

    /** Feedback is being posted. */
    object Sending : FeedbackState()

    /**
     * Feedback was posted as a topic.
     * @property topic The created topic as returned by Ravelry.
     */
    data class Sent(val topic: Topic) : FeedbackState()

    /**
     * Ravelry refused the post with 403 — the user isn't a posting member of the support
     * group. Surfaced distinctly so the UI can prompt them to join rather than showing a
     * generic error (and, unlike a 401, re-authenticating wouldn't help — see issue #82).
     */
    object NeedsMembership : FeedbackState()

    /**
     * Submission failed; the composer keeps its text so nothing is lost.
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : FeedbackState()
}

/**
 * Drives the "Send feedback" screen: posts the user's report as a new topic in the
 * FiberSocial App Support group's forum ([SupportGroup.FORUM_ID]).
 *
 * @param apiClient Used to create the topic.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class FeedbackViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
    private val _state = MutableStateFlow<FeedbackState>(FeedbackState.Idle)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Counts account resets. A send that started before a reset is dropped when it ends. */
    private var sessionGeneration = 0

    /** Observable state of the current feedback submission. */
    val state: StateFlow<FeedbackState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /**
     * Posts feedback as a new topic in the support group's forum. [title] is the report's
     * subject (posted with an `[App Feedback]` prefix — see [feedbackTitle]); [description]
     * is the body; [details] is optional app/device context appended under a divider (the
     * user can edit or clear it in the composer). Blank title/description and double-submits
     * are ignored; a 403 (not a posting member) becomes [FeedbackState.NeedsMembership]
     * rather than an error.
     */
    fun send(title: String, description: String, details: String = "") {
        val subject = title.trim()
        val desc = description.trim()
        if (subject.isEmpty() || desc.isEmpty() || _state.value is FeedbackState.Sending) return
        val topicTitle = feedbackTitle(subject)
        val body = feedbackBody(desc, details)
        _state.value = FeedbackState.Sending
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            try {
                val topic = apiClient.createTopic(SupportGroup.FORUM_ID, topicTitle, body)
                if (generation != sessionGeneration) return@launch
                AppLog.d("FeedbackViewModel sent feedback topic ${topic.id}")
                _state.value = FeedbackState.Sent(topic)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("FeedbackViewModel.send session expired")
                _state.value = FeedbackState.Idle
                sessionExpirySignal.signal(expiryToken)
            } catch (e: ForbiddenException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("FeedbackViewModel.send forbidden — needs group membership")
                _state.value = FeedbackState.NeedsMembership
            } catch (e: Exception) {
                if (generation != sessionGeneration) return@launch
                AppLog.error("FeedbackViewModel.send error", e)
                _state.value = FeedbackState.Error(e.message?.takeIf { it.isNotBlank() } ?: "Couldn't send feedback")
            }
        }
    }

    /** Clears [FeedbackState.Sent] back to [FeedbackState.Idle] once the UI has acknowledged it. */
    fun acknowledgeSent() {
        if (_state.value is FeedbackState.Sent) _state.value = FeedbackState.Idle
    }

    /**
     * Clears a stale terminal state ([Error]/[NeedsMembership]/[Sent]) when the screen opens
     * or closes. No-op mid-send: the in-flight result still needs to land somewhere.
     */
    fun reset() {
        if (_state.value !is FeedbackState.Sending) _state.value = FeedbackState.Idle
    }

    /**
     * Unlike [reset], also drops a send that is still in flight: its account is gone.
     * The request itself is not cancelled. Its result, success or failure, is ignored.
     */
    override fun resetSession() {
        sessionGeneration++
        sessionExpirySignal.drain()
        _state.value = FeedbackState.Idle
    }
}

/** The topic title for a feedback report: the user's [subject], `[App Feedback]`-prefixed and clamped. */
fun feedbackTitle(subject: String): String =
    (TITLE_PREFIX + subject.trim()).take(MAX_TITLE_LENGTH)

/** The topic body: the report, with any app/device [details] appended under a divider. */
fun feedbackBody(description: String, details: String): String {
    val desc = description.trim()
    val info = details.trim()
    return if (info.isEmpty()) desc else "$desc\n\n---\n$info"
}
