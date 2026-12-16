package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.html.toPlainText
import com.myhobbyislearning.fibersocial.feed.html.previewInlines

/**
 * How many characters of body text a conversation row's preview asks for. The row renders
 * one ellipsized line, so this only bounds how much text is parsed and flattened — a few
 * dozen visible characters plus slack for whitespace collapsing.
 */
private const val MESSAGE_PREVIEW_MAX_LENGTH = 160

private val WHITESPACE_RUN = Regex("\\s+")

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
 * Whitespace runs are collapsed to single spaces because block joins, hard breaks and the
 * source HTML's own indentation all survive flattening as literal whitespace, and a
 * one-line row would otherwise render a ragged gap mid-sentence.
 *
 * @param contentHtml the message's `content_html`, or `null` when the body was not fetched
 *   — the list endpoint's `list` shape omits it; `output_format=full` supplies it (see
 *   `RavelryApiClient.getMessages`).
 *   A row with no preview is a degraded row, never a broken one.
 */
fun messagePreviewText(contentHtml: String?): String {
    if (contentHtml.isNullOrBlank()) return ""
    val document = HtmlPostParser.parse(contentHtml)
    return document.previewInlines(MESSAGE_PREVIEW_MAX_LENGTH).toPlainText()
        .replace(WHITESPACE_RUN, " ")
        .trim()
}
