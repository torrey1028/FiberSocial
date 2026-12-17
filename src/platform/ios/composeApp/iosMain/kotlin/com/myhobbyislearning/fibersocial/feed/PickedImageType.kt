package com.myhobbyislearning.fibersocial.feed

/** Length of NSUUID's canonical string form (`8-4-4-4-12` hex groups + 4 hyphens). */
private const val NSUUID_STRING_LENGTH = 36

/**
 * The picker writes the tmp file as "<NSUUID>-<original name>" (see rememberImagePicker).
 * NSUUID's canonical string is a fixed 36 chars and itself contains hyphens, so drop that
 * "<uuid>-" prefix by its known length — substringAfter('-') would cut inside the UUID and
 * mangle the recovered name.
 */
internal fun pickedImageFileName(path: String): String =
    path.substringAfterLast('/').drop(NSUUID_STRING_LENGTH + 1)

/** What to do with a picked file: upload its bytes as they are, or transcode to JPEG. */
internal sealed interface PickedImageType {
    /** Upload verbatim under [mimeType]. */
    data class Verbatim(val mimeType: String) : PickedImageType

    /** Not a web format (HEIC and the like): decode, then re-encode as JPEG. */
    data object TranscodeToJpeg : PickedImageType
}

/** Lower-cased extension of [fileName], or empty when it has none. */
internal fun pickedImageExtension(fileName: String): String =
    fileName.substringAfterLast('.', "").lowercase()

internal fun pickedImageType(fileName: String): PickedImageType =
    when (pickedImageExtension(fileName)) {
        "jpg", "jpeg" -> PickedImageType.Verbatim("image/jpeg")
        "png" -> PickedImageType.Verbatim("image/png")
        "gif" -> PickedImageType.Verbatim("image/gif")
        else -> PickedImageType.TranscodeToJpeg
    }

/** The upload name after a JPEG transcode: the original base name with a `.jpg` extension. */
internal fun transcodedJpegName(fileName: String): String =
    "${fileName.substringBeforeLast('.').ifEmpty { "image" }}.jpg"
