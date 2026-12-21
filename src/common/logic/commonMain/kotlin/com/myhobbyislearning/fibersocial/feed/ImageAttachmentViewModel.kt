package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State of an in-flight image attachment upload for a composer (new topic or reply).
 */
sealed class ImageAttachmentState {
    /** No upload in flight. */
    object Idle : ImageAttachmentState()

    /** The image is being uploaded and converted into an attachment. */
    object Uploading : ImageAttachmentState()

    /**
     * The attachment is hosted on Ravelry; the composer should insert [markdown] into its
     * draft and acknowledge via [ImageAttachmentViewModel.acknowledgeInserted].
     * @property markdown Ready-to-insert markdown image reference, e.g. `![](/attached/...)`.
     */
    data class Ready(val markdown: String) : ImageAttachmentState()

    /**
     * The upload failed; the composer keeps its draft and may retry.
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : ImageAttachmentState()
}

/**
 * An image loaded from the device, ready to upload.
 *
 * @property fileName Display name of the picked file, sent as the multipart filename.
 * @property contentType MIME type of the image.
 * @property bytes Raw image data.
 */
class UploadableImage(val fileName: String, val contentType: String, val bytes: ByteArray)

/**
 * Drives one composer's attach-image flow: uploads picked image bytes via
 * [RavelryApiClient.uploadForumImage] and exposes the resulting markdown for the
 * composer to insert into its draft.
 *
 * Each composer (new topic, reply) gets its own instance so an upload for one can
 * never deliver its markdown into the other's draft. The host screen calls [reset]
 * when the composer opens or closes; that cancels any in-flight upload, so a result
 * belonging to an abandoned draft can never be inserted into a later one.
 *
 * @param apiClient Used to upload the image and create the attachment.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class ImageAttachmentViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
    private val _state = MutableStateFlow<ImageAttachmentState>(ImageAttachmentState.Idle)
    private val sessionExpirySignal = SessionExpirySignal()
    private var uploadJob: Job? = null

    /** Observable state of the current attachment upload. */
    val state: StateFlow<ImageAttachmentState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /** Uploads an already-loaded image; see [attach] with a loader for the full contract. */
    fun attach(fileName: String, contentType: String, bytes: ByteArray) =
        attach { UploadableImage(fileName, contentType, bytes) }

    /**
     * Loads an image via [loadImage] and uploads it as an attachment. State flips to
     * [ImageAttachmentState.Uploading] immediately — before the (possibly slow) load —
     * so the UI shows progress from the tap and a second pick made during the load is
     * ignored like any other double-submit, not silently dropped mid-flow. A `null`
     * from [loadImage] reports an unreadable image. Oversized images are rejected
     * locally — Ravelry caps an upload POST at 50 MB and would answer 413 anyway.
     * A missing Extras subscription (the server's 403 on `extras/create_attachment`)
     * surfaces as a self-explanatory [ImageAttachmentState.Error].
     */
    fun attach(loadImage: suspend () -> UploadableImage?) {
        if (_state.value is ImageAttachmentState.Uploading) return
        _state.value = ImageAttachmentState.Uploading
        val expiryToken = sessionExpirySignal.token()
        uploadJob = scope.launch {
            val image = loadImage()
            when {
                image == null ->
                    _state.value = ImageAttachmentState.Error("Couldn't read that image from your device.")
                image.bytes.size > MAX_UPLOAD_BYTES ->
                    _state.value = ImageAttachmentState.Error("That image is larger than Ravelry's 50 MB upload limit.")
                else -> upload(image, expiryToken)
            }
        }
    }

    private suspend fun upload(image: UploadableImage, expiryToken: SessionExpirySignal.Token) {
        try {
            val imagePath = apiClient.uploadForumImage(image.fileName, image.contentType, image.bytes)
            AppLog.d("ImageAttachmentViewModel uploaded ${image.fileName} -> $imagePath")
            _state.value = ImageAttachmentState.Ready("![]($imagePath)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            AppLog.d("ImageAttachmentViewModel.attach session expired")
            _state.value = ImageAttachmentState.Idle
            sessionExpirySignal.signal(expiryToken)
        } catch (e: ForbiddenException) {
            // Attachment hosting is a Ravelry Extras feature; the API answers 403
            // for accounts without the subscription.
            AppLog.error("ImageAttachmentViewModel.attach forbidden", e)
            _state.value = ImageAttachmentState.Error(EXTRAS_REQUIRED_MESSAGE)
        } catch (e: Exception) {
            AppLog.error("ImageAttachmentViewModel.attach error", e)
            _state.value = ImageAttachmentState.Error(e.message ?: "Failed to upload the image")
        }
    }

    /**
     * Hands the composer ready-made [markdown] for an image that already lives on
     * Ravelry (e.g. a picked project photo) — no upload needed, so this is free for
     * everyone rather than gated on Extras. Ignored while an upload is in flight,
     * same as [attach].
     */
    fun insertExisting(markdown: String) {
        if (_state.value is ImageAttachmentState.Uploading) return
        _state.value = ImageAttachmentState.Ready(markdown)
    }

    /** Resets [state] from [ImageAttachmentState.Ready] back to Idle once the markdown is in the draft. */
    fun acknowledgeInserted() {
        if (_state.value is ImageAttachmentState.Ready) _state.value = ImageAttachmentState.Idle
    }

    /**
     * Clears the flow when the composer opens or closes: cancels any in-flight upload
     * and returns to [ImageAttachmentState.Idle]. Cancelling (rather than letting the
     * upload land) is what guarantees a result belonging to an abandoned draft can
     * never be inserted into a different draft later.
     */
    fun reset() {
        uploadJob?.cancel()
        uploadJob = null
        _state.value = ImageAttachmentState.Idle
    }

    override fun resetSession() {
        reset()
        sessionExpirySignal.drain()
    }

    companion object {
        /** Ravelry's documented cap on a single upload POST. */
        const val MAX_UPLOAD_BYTES = 50 * 1024 * 1024

        /** Shown when `extras/create_attachment` answers 403 (no Extras subscription). */
        const val EXTRAS_REQUIRED_MESSAGE =
            "Uploading images to posts requires a Ravelry Extras subscription on your Ravelry account."
    }
}

/**
 * Appends an image's markdown to a draft body: on its own paragraph, so the image
 * renders as a block instead of gluing onto the last line of text.
 */
fun appendImageMarkdown(body: String, imageMarkdown: String): String =
    if (body.isBlank()) imageMarkdown else body.trimEnd() + "\n\n" + imageMarkdown
