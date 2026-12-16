package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.UnexpectedResponseException

/**
 * Resolves the `action` of a scraped form to the https URL to POST to. Every scraped-form
 * POST goes through this one function, so the session cookie is never sent to a foreign host.
 *
 * Rules (the page URL is the page the form was scraped from):
 * - Absolute `https://` URL on a Ravelry host: used as is (scheme and host lowercased).
 * - Absolute `http://` URL on a Ravelry host: upgraded to https.
 * - Protocol-relative `//host/x`: https, same host check.
 * - Root-relative `/x`: same host as [pageUrl] (RFC 3986 section 5.2.2).
 * - Document-relative `x`, `../x`, `?q`, `#f`, or empty: resolved against [pageUrl] (RFC 3986
 *   section 5.2). An empty action is the page URL without its fragment.
 * - Any other host, any other scheme (`javascript:`, `data:`, `file:`), userinfo, a port other
 *   than the scheme default, a backslash, a control character or a space: rejected.
 *
 * A Ravelry host is `www.ravelry.com` or `ravelry.com`. No other subdomain is allowed, because
 * the caller attaches the session cookie by hand to the host this returns. Add a host only
 * when a real form needs it.
 *
 * @throws UnexpectedResponseException if the action is rejected. The message has no URL in it.
 */
internal fun resolveFormAction(action: String, pageUrl: String): String {
    val ref = action.trim()
    if (ref.any { it <= ' ' || it == '\\' || it == '\u007f' }) reject()

    val scheme = SCHEME.find(ref)?.groupValues?.get(1)?.lowercase()
    if (scheme != null) {
        if (scheme != "https" && scheme != "http") reject()
        val afterScheme = ref.substring(scheme.length + 1)
        if (!afterScheme.startsWith("//")) reject()
        return absolute(afterScheme.substring(2), scheme)
    }
    if (ref.startsWith("//")) return absolute(ref.substring(2), "https")

    val base = BaseUrl.split(pageUrl)
    val (refPath, refQuery, refFragment) = splitRef(ref)
    if (ref.startsWith("/")) {
        return "https://${base.host}" + join(removeDotSegments(refPath), refQuery, refFragment)
    }
    val path: String
    val query: String?
    when {
        refPath.isEmpty() -> {
            path = base.path
            query = refQuery ?: base.query
        }
        else -> {
            path = removeDotSegments(base.path.substringBeforeLast('/', "") + "/" + refPath)
            query = refQuery
        }
    }
    return "https://${base.host}" + join(path, query, refFragment)
}

private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):")

private fun reject(): Nothing =
    throw UnexpectedResponseException("Ravelry sent a form this app can't safely submit.")

private class BaseUrl(val host: String, val path: String, val query: String?) {
    companion object {
        /** Splits and validates an absolute page URL. Throws on a bad or foreign page URL. */
        fun split(url: String): BaseUrl {
            val m = SCHEME.find(url) ?: reject()
            val s = m.groupValues[1].lowercase()
            if (s != "https" && s != "http") reject()
            val rest = url.substring(m.value.length)
            if (!rest.startsWith("//")) reject()
            val (host, tail) = hostAndTail(rest.substring(2), s)
            val (path, query, _) = splitRef(tail)
            return BaseUrl(host, path.ifEmpty { "/" }, query)
        }
    }
}

private fun absolute(afterSlashes: String, scheme: String): String {
    val (host, tail) = hostAndTail(afterSlashes, scheme)
    val (path, query, fragment) = splitRef(tail)
    return "https://$host" + join(removeDotSegments(path.ifEmpty { "/" }), query, fragment)
}

/** Returns the validated lowercase host and the rest (path, query, fragment) of [s]. */
private fun hostAndTail(s: String, scheme: String): Pair<String, String> {
    val end = s.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) s.length else it }
    val authority = s.substring(0, end)
    if ('@' in authority) reject()
    val colon = authority.indexOf(':')
    val host = (if (colon < 0) authority else authority.substring(0, colon)).lowercase()
    if (colon >= 0) {
        val port = authority.substring(colon + 1)
        val default = if (scheme == "https") "443" else "80"
        if (port.isNotEmpty() && port != default) reject()
    }
    // Check the raw characters first: only ASCII letters, digits, "-" and "." can be in a host.
    // This rejects "%" (an encoded host) and non-ASCII look-alike letters.
    if (authority.substringBefore(':').any { !(it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '.') }) reject()
    if (host != "www.ravelry.com" && host != "ravelry.com") reject()
    return host to s.substring(end)
}

private fun splitRef(ref: String): Triple<String, String?, String?> {
    val hash = ref.indexOf('#')
    val fragment = if (hash >= 0) ref.substring(hash + 1) else null
    val noFrag = if (hash >= 0) ref.substring(0, hash) else ref
    val q = noFrag.indexOf('?')
    val query = if (q >= 0) noFrag.substring(q + 1) else null
    return Triple(if (q >= 0) noFrag.substring(0, q) else noFrag, query, fragment)
}

private fun join(path: String, query: String?, fragment: String?): String =
    path + (query?.let { "?$it" } ?: "") + (fragment?.let { "#$it" } ?: "")

/** RFC 3986 section 5.2.4, treating `%2e` as a dot like browsers do. */
private fun removeDotSegments(path: String): String {
    val out = ArrayDeque<String>()
    val segments = path.split('/')
    segments.forEachIndexed { i, seg ->
        val last = i == segments.lastIndex
        when (seg.lowercase().replace("%2e", ".")) {
            "." -> if (last) out.addLast("")
            ".." -> {
                if (out.size > 1) out.removeLast()
                if (last) out.addLast("")
            }
            else -> out.addLast(seg)
        }
    }
    val joined = out.joinToString("/")
    return if (path.startsWith("/") && !joined.startsWith("/")) "/$joined" else joined
}
