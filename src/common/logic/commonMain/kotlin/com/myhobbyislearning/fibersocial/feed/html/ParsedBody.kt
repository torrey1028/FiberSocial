package com.myhobbyislearning.fibersocial.feed.html

/**
 * A parsed [PostDocument] together with the two source strings it was parsed from, kept on
 * the model (`Post`, `FeedItem`, `Message`) so a screen does not parse the body again on
 * every composition or every return to it.
 *
 * The sources are kept so a copy of the model that changes the text (an edit, a body filled
 * in later) can never show the old document: the accessors ([bodyDocument],
 * [summaryDocument], [messageDocument]) use the cached document only when it matches the
 * model's current text, and parse again when it does not.
 *
 * A model gets one from the API layer, off the main thread (`withParsedBody`,
 * `withParsedSummary`). It is never part of the Ravelry JSON.
 */
data class ParsedBody(
    val primary: String,
    val secondary: String,
    val document: PostDocument,
) {
    /** Whether this document was parsed from exactly these two strings. */
    fun matches(primary: String, secondary: String): Boolean =
        this.primary == primary && this.secondary == secondary
}
