package com.myhobbyislearning.fibersocial.feed

import kotlin.test.Test
import kotlin.test.assertEquals

class RjsPayloadTest {

    @Test
    fun decodesSimpleEscapes() {
        assertEquals("a\"b'c\nd\re\tf/g", unescapeRjsPayload("""a\"b\'c\nd\re\tf\/g"""))
    }

    @Test
    fun decodesUnicodeAndHexEscapes() {
        assertEquals("<b>é</b>", unescapeRjsPayload("\\u003Cb>\\u00e9\\x3c/b>"))
    }

    @Test
    fun decodesSurrogatePairs() {
        assertEquals("🧶", unescapeRjsPayload("\\uD83E\\uDDF6"))
    }

    @Test
    fun escapedBackslashBeforeQuoteIsOneBackslashAndOneQuote() {
        // JS source: \\\"  ->  \"
        assertEquals("\\\"", unescapeRjsPayload("\\\\\\\""))
    }

    @Test
    fun escapedBackslashBeforeNIsNotANewline() {
        // JS source: \\n  ->  backslash, n
        assertEquals("\\n", unescapeRjsPayload("\\\\n"))
    }

    @Test
    fun escapedBackslashBeforeUnicodeEscapeIsNotDecoded() {
        assertEquals("\\u003C", unescapeRjsPayload("\\\\u003C"))
    }

    @Test
    fun decodedOutputIsNotScannedAgain() {
        // The unicode escape for a backslash must not start a second escape.
        assertEquals("\\n", unescapeRjsPayload("\\u005Cn"))
    }

    @Test
    fun plainHtmlPassesThrough() {
        val html = "<form action=\"/x\"><input value='a/b'></form>"
        assertEquals(html, unescapeRjsPayload(html))
    }

    @Test
    fun malformedEscapesAndLoneTrailingBackslashStayAsTheyAre() {
        assertEquals("\\u12 \\xZZ end\\", unescapeRjsPayload("\\u12 \\xZZ end\\"))
    }

    @Test
    fun unknownEscapesDropTheBackslashLikeJs() {
        assertEquals("q", unescapeRjsPayload("\\q"))
    }

    @Test
    fun railsDollarAndBacktickEscapesDecode() {
        assertEquals("cost \$5 `x`", unescapeRjsPayload("cost \\$5 \\`x\\`"))
    }

    @Test
    fun decodesAWholeRjsCall() {
        val raw = """Element.update("state_options", "<option value=\"1\">Ohio<\/option>");"""
        assertEquals(
            """Element.update("state_options", "<option value="1">Ohio</option>");""",
            unescapeRjsPayload(raw),
        )
    }
}
