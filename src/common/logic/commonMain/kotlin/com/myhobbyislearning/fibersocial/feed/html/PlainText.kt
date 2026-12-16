package com.myhobbyislearning.fibersocial.feed.html

/**
 * The one flattener from an inline run to bare text. Every plain-text preview uses it.
 *
 * - [Inline.Text] and [Inline.Code] keep their text.
 * - [Inline.Styled] and [Inline.Link] give the text of their children (the link target is dropped).
 * - An inline emoji gives its alt text. A content photo gives nothing.
 * - [Inline.HardBreak] gives one space.
 *
 * The `when` has no `else`, so a new [Inline] variant is a compile error here.
 */
fun List<Inline>.toPlainText(): String = buildString { appendPlainText(this@toPlainText) }

private fun StringBuilder.appendPlainText(inlines: List<Inline>) {
    inlines.forEach { inline ->
        when (inline) {
            is Inline.Text -> append(inline.text)
            is Inline.Code -> append(inline.text)
            is Inline.Styled -> appendPlainText(inline.children)
            is Inline.Link -> appendPlainText(inline.children)
            is Inline.Image -> if (inline.isInlineEmoji) append(inline.alt)
            Inline.HardBreak -> append(' ')
        }
    }
}
