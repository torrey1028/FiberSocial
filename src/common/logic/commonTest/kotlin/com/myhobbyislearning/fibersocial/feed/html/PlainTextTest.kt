package com.myhobbyislearning.fibersocial.feed.html

import kotlin.test.Test
import kotlin.test.assertEquals

class PlainTextTest {

    @Test
    fun `an empty run gives an empty string`() {
        assertEquals("", emptyList<Inline>().toPlainText())
    }

    @Test
    fun `text and code keep their text`() {
        assertEquals("use ktor now", listOf(Inline.Text("use "), Inline.Code("ktor"), Inline.Text(" now")).toPlainText())
    }

    @Test
    fun `styled runs and links give the text of their children`() {
        val run = listOf(
            Inline.Styled(InlineStyle.BOLD, listOf(Inline.Text("Please use"))),
            Inline.Text(" this "),
            Inline.Link("https://x.example/patterns", listOf(Inline.Text("thread"))),
        )
        assertEquals("Please use this thread", run.toPlainText())
    }

    @Test
    fun `an inline emoji gives its alt text and a photo gives nothing`() {
        val run = listOf(
            Inline.Text("hi "),
            Inline.Image(url = "https://img/smile.png", alt = ":smile:", cssClass = "emo"),
            Inline.Image(url = "https://img/socks.jpg", alt = "socks"),
        )
        assertEquals("hi :smile:", run.toPlainText())
    }

    @Test
    fun `a hard break gives one space`() {
        assertEquals("a b", listOf(Inline.Text("a"), Inline.HardBreak, Inline.Text("b")).toPlainText())
    }

    @Test
    fun `entities and quotes decode when the run comes from HTML`() {
        val doc = HtmlPostParser.parse(
            "<p>It&#39;s a &amp; b &#8217;c&#8217;</p><blockquote><p>quoted <a href=\"https://x.example\">link</a></p></blockquote>",
        )
        val text = doc.previewInlines().toPlainText()
        assertEquals("It's a & b ’c’ quoted link", text)
    }
}
