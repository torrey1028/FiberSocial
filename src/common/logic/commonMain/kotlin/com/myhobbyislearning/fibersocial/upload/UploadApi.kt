package com.myhobbyislearning.fibersocial.upload

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RAVELRY_API_BASE_URL
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.lenientJson
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The upload domain: image upload and attachment creation, in Ravelry's three steps.
 * `upload/request_token` issues a one-time token, `upload/image` takes the multipart
 * file data, and `extras/create_attachment` turns the uploaded image into a hosted
 * attachment. [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here
 * and keeps the caller-facing contract in its KDoc.
 *
 * Steps 1 and 3 use the shared JSON transport. Step 2 uses the bare [httpClient]:
 * `upload/image` takes no OAuth headers.
 */
internal class UploadApi(
    private val json: RavelryJsonTransport,
    private val httpClient: HttpClient,
) {

    suspend fun uploadForumImage(fileName: String, contentType: String, bytes: ByteArray): String {
        val tokenRaw = try {
            json.post(RavelryEndpoints.UPLOAD_REQUEST_TOKEN)
        } catch (e: ForbiddenException) {
            // Only create_attachment's 403 means "no Extras subscription" (which callers
            // map to an upsell message); a 403 here is some other authorization problem
            // and must not masquerade as one.
            error("Ravelry denied the upload token request (HTTP 403).")
        }
        val uploadToken = runCatching { lenientJson.decodeFromString<UploadTokenResponse>(tokenRaw).uploadToken }
            .getOrElse {
                // A 2xx body of the wrong shape (the JSON transport throws for non-2xx);
                // the raw SerializationException text must not reach the composer.
                // tokenRaw is a raw upload_token response body — never log it directly
                // (issue #395): shape and length only.
                val looksLikeHtml = tokenRaw.trimStart().startsWith("<")
                AppLog.d(
                    "uploadForumImage unexpected token response " +
                        "(${tokenRaw.length} chars, looks like ${if (looksLikeHtml) "HTML" else "JSON/other"})",
                )
                error("Unexpected Ravelry response requesting an upload token.")
            }

        // Deliberately NOT via the JSON transport: the one-time upload_token alone
        // authorizes upload/image, so a 401/403 here can't be fixed by a token refresh
        // and must not be treated as one.
        val uploadResponse = httpClient.post(RAVELRY_API_BASE_URL + RavelryEndpoints.UPLOAD_IMAGE) {
            setBody(
                MultiPartFormDataContent(
                    formData {
                        append("upload_token", uploadToken)
                        append(
                            "file0",
                            bytes,
                            Headers.build {
                                append(HttpHeaders.ContentType, contentType)
                                // Stripped rather than escaped: a quote or backslash inside a
                                // filename would terminate/escape the header parameter early,
                                // and control characters (CR/LF from a hostile provider's
                                // DISPLAY_NAME) make Ktor's header validation throw.
                                val safeName = fileName.filter { it.code >= 0x20 && it != '"' && it != '\\' }
                                append(HttpHeaders.ContentDisposition, "filename=\"$safeName\"")
                            },
                        )
                    },
                ),
            )
        }
        if (!uploadResponse.status.isSuccess()) {
            error("Image upload failed: HTTP ${uploadResponse.status.value}")
        }
        val imageId = parseUploadedImageId(uploadResponse.bodyAsText())

        val attachmentRaw = json.post(RavelryEndpoints.EXTRAS_CREATE_ATTACHMENT, form = Parameters.build { append("image_id", imageId.toString()) })
        return runCatching { lenientJson.decodeFromString<AttachmentResponse>(attachmentRaw).imagePath }
            .getOrElse {
                AppLog.d("uploadForumImage unexpected attachment response (${attachmentRaw.length} chars)")
                error("Unexpected Ravelry response creating the attachment.")
            }
    }

    /**
     * Extracts `file0`'s `image_id` from an `upload/image` response. The docs' prose says
     * the result is keyed by file parameter (`{"uploads": {"file0": {"image_id": 16}}}`)
     * while their example wraps each key in an array element
     * (`{"uploads": [{"file0": {"image_id": 16}}]}`) — accept both shapes.
     */
    private fun parseUploadedImageId(raw: String): Long {
        val uploads = runCatching { lenientJson.parseToJsonElement(raw).jsonObject["uploads"] }.getOrNull()
        val entry = when (uploads) {
            is JsonObject -> uploads["file0"]
            is JsonArray -> uploads.filterIsInstance<JsonObject>().firstNotNullOfOrNull { it["file0"] }
            else -> null
        }
        return (entry as? JsonObject)?.get("image_id")?.jsonPrimitive?.longOrNull
            ?: run {
                AppLog.d("uploadForumImage unexpected upload response (${raw.length} chars)")
                error("Unexpected Ravelry response — the image may not have uploaded.")
            }
    }

    @Serializable private data class UploadTokenResponse(@SerialName("upload_token") val uploadToken: String)
    @Serializable private data class AttachmentResponse(@SerialName("image_path") val imagePath: String)
}
