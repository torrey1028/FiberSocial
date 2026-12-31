package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.html.ParsedBody
import com.myhobbyislearning.fibersocial.feed.html.PostDocument
import com.myhobbyislearning.fibersocial.feed.html.toPlainText
import com.myhobbyislearning.fibersocial.feed.html.previewInlines

/**
 * The default number of characters of body text a conversation row's preview asks for. The
 * row renders one ellipsized line, so this only bounds how much text is parsed and
 * flattened. The limit counts characters BEFORE whitespace collapse, so a caller that must
 * know whether the collapsed text is longer than its own limit (a notification) passes
 * [Int.MAX_VALUE] and truncates after the collapse.
 */
private const val MESSAGE_PREVIEW_MAX_LENGTH = 160

// U+00A0 is what `&nbsp;` decodes to. `\s` does not match it on the JVM, so list it here.
private val WHITESPACE_RUN = Regex("[\\s\u00A0]+")

/**
 * Flattens a message body ([Message.contentHtml]) to the single line of plain text a
 * conversation row previews. Empty string when there is no body — see the note below on
 * why that is a routine, expected outcome and not an error.
 *
 * ## This REUSES the existing preview machinery rather than adding a flattener
 *
 * Bodies arrive as `content_html` and nothing else: Ravelry's `content` is write-only, so
 * HTML is the only body that exists. That is already a solved problem here —
 * [HtmlPostParser] is the project's single HTML→`PostDocument` converter (adding a second
 * HTML path is an explicit project trap), and [previewInlines] is the existing walker that
 * collapses a document to a compact preview run.
 *
 * So this adds no walker: parse with [HtmlPostParser], flatten with [previewInlines], then
 * fold the inline run to a `String` with the shared `List<Inline>.toPlainText()`. The message
 * row and the notification text both come from here, so they agree by construction.
 *
 * A quoted earlier message (`<blockquote>`) is left out when the reply has text of its own,
 * as mail clients do; a message that is only a quote previews the quote. Feed previews keep
 * their quotes.
 *
 * Whitespace runs are collapsed to single spaces because block joins, hard breaks and the
 * source HTML's own indentation all survive flattening as literal whitespace, and a
 * one-line row would otherwise render a ragged gap mid-sentence.
 *
 * @param contentHtml the message's `content_html`, or `null` when the body was not fetched
 *   — the list endpoint's `list` shape omits it; `output_format=full` supplies it (see
 *   `RavelryApiClient.getMessages`).
 *   A row with no preview is a degraded row, never a broken one.
 * @param maxLength how many characters of body text to read before whitespace collapse.
 */
fun messagePreviewText(contentHtml: String?, maxLength: Int = MESSAGE_PREVIEW_MAX_LENGTH): String {
    if (contentHtml.isNullOrBlank()) return ""
    return flattenPreview(HtmlPostParser.parse(contentHtml), maxLength)
}

/**
 * [messagePreviewText] for a [message], which reuses the document parsed off the main thread
 * when the message was loaded ([withParsedBody]) instead of parsing the body again.
 */
fun messagePreviewLine(message: Message?, maxLength: Int = MESSAGE_PREVIEW_MAX_LENGTH): String {
    if (message == null || message.contentHtml.isNullOrBlank()) return ""
    return flattenPreview(message.messageDocument(), maxLength)
}

internal fun flattenPreview(document: PostDocument, maxLength: Int): String =
    document.previewInlines(maxLength, skipQuotes = true).toPlainText()
        .replace(WHITESPACE_RUN, " ")
        .trim()

/**
 * The document to render for this message's body: the one parsed when the message was
 * loaded, or a fresh parse when there is none or [Message.contentHtml] changed since. A body
 * that is null or blank gives an empty document.
 */
fun Message.messageDocument(): PostDocument {
    val html = contentHtml.orEmpty()
    return parsedBody?.takeIf { it.matches(html, "") }?.document ?: HtmlPostParser.parse(html)
}

/**
 * This message with its body parsed and kept on it, when it has one. Call it off the main
 * thread.
 */
fun Message.withParsedBody(): Message {
    val html = contentHtml
    if (html.isNullOrBlank()) return this
    return copy(parsedBody = ParsedBody(html, "", HtmlPostParser.parse(html)))
}
