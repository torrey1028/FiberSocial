package com.myhobbyislearning.fibersocial.feed.html

private const val RAVELRY_ORIGIN = "https://www.ravelry.com"

/**
 * Resolves an image source to an https URL an image loader can fetch, or null when the
 * source is not allowed.
 *
 * Ravelry emits post photos with site-relative paths (`/attached/...`, `/forum-images/...`,
 * confirmed against live `posts.json` captures for issue #102); those resolve against
 * the www origin. Protocol-relative `//host/...` sources get an explicit `https` scheme,
 * and `http://` sources are upgraded to `https://`. Every other scheme (`file:`,
 * `content:`, `data:`, `javascript:`, ...) and every scheme-less relative path is
 * rejected (issue #579). So is a source with no host (`https://`, `///x`).
 *
 * One rule for every image the app loads: the post parsers and the UI call sites that
 * take URLs straight from the API (avatars, group badges, project photos; issue #585)
 * all go through here. A null result means "show the placeholder, never load".
 */
fun safeImageUrl(src: String?): String? {
    val url = src?.trim() ?: return null
    val resolved = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> "$RAVELRY_ORIGIN$url"
        url.startsWith("https://", ignoreCase = true) -> "https://" + url.substring("https://".length)
        url.startsWith("http://", ignoreCase = true) -> "https://" + url.substring("http://".length)
        else -> return null
    }
    val host = resolved.removePrefix("https://")
    return if (host.isEmpty() || host.startsWith("/")) null else resolved
}
