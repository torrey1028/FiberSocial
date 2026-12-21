package com.myhobbyislearning.fibersocial.feed

/**
 * Unescapes the HTML carried inside one of Ravelry's RJS (Rails-JavaScript) responses.
 *
 * Ravelry's own UI drives most in-page updates through Prototype.js
 * `Ajax.Request`, and Rails answers those with executable JavaScript rather than markup
 * — e.g. `Element.update("prepare_flag_contents", "<form ...>")`. The markup is
 * a JS *string literal*: angle brackets arrive as `\uXXXX` escapes, quotes as `\"`,
 * newlines as `\n`, slashes as `\/`. It has to be unescaped before it parses as HTML at
 * all (confirmed on-device for the states lookup, the first response of this shape this
 * app consumed).
 *
 * The text is read in a single pass, left to right, as a JS string literal is: each
 * escape is decoded once, and the result is never scanned again. So an escaped backslash
 * followed by a quote (backslash, backslash, backslash, quote) gives a backslash and a quote.
 * An escaped character with no special meaning stands for itself (`\$` is `$`). This
 * is not a full JS decoder: `\0` and `\v` give `0` and `v` (not NUL and a vertical tab),
 * and a backslash before a line break gives the line break (JS drops both); Ravelry's
 * markup does not use these. A malformed
 * `\u`/`\x` escape, or a lone trailing backslash, is kept as it came.
 *
 * Plain HTML passes through unchanged in practice — the escape sequences this reverses
 * don't occur in Ravelry's server-rendered markup — so callers can hand a response body
 * here without first knowing which of the two shapes they got.
 */
internal fun unescapeRjsPayload(raw: String): String {
    if ('\\' !in raw) return raw
    val out = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        if (c != '\\' || i + 1 >= raw.length) {
            out.append(c)
            i++
            continue
        }
        val next = raw[i + 1]
        val simple = when (next) {
            '\\', '"', '\'', '/' -> next
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'b' -> '\b'
            'f' -> '\u000C'
            else -> null
        }
        if (simple != null) {
            out.append(simple)
            i += 2
            continue
        }
        val digits = when (next) {
            'u' -> 4
            'x' -> 2
            else -> 0
        }
        val code = if (digits > 0) hexValue(raw, i + 2, digits) else null
        if (code != null) {
            out.append(code.toChar())
            i += 2 + digits
        } else if (digits > 0) {
            // A malformed \u or \x escape: keep it as it came.
            out.append(c)
            i++
        } else {
            // Any other escaped character stands for itself, as in JS. Rails escape_javascript
            // emits \$ and \` this way.
            out.append(next)
            i += 2
        }
    }
    return out.toString()
}

/** The value of the [length] hex digits of [text] that start at [start], or null if they are not all hex digits. */
private fun hexValue(text: String, start: Int, length: Int): Int? {
    if (start + length > text.length) return null
    var value = 0
    for (k in start until start + length) {
        val digit = text[k].digitToIntOrNull(16) ?: return null
        value = value * 16 + digit
    }
    return value
}
