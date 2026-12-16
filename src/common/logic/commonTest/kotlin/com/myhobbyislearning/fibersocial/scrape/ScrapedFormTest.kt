package com.myhobbyislearning.fibersocial.scrape

import com.fleeksoft.ksoup.Ksoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScrapedFormTest {

    private val html = """
        <html><head><meta name="authenticity-token" content="tok-1"></head><body>
        <form id="a">
          <input type="hidden" name="authenticity_token" value="t1">
          <input type="hidden" name="_method" value="put">
          <input type="hidden" value="no-name">
          <input type="text" name="visible" value="x">
        </form>
        <form id="b"><input type="hidden" name="authenticity_token" value="t2"><input type="hidden" name="step" value="venue"></form>
        <select id="s"><option value="">Pick</option><option value="1">  One </option><option value="2" selected>Two</option></select>
        </body></html>
    """.trimIndent()
    private val doc = Ksoup.parse(html)

    @Test
    fun hiddenFieldsSkipsUnnamedAndNonHiddenInputs() {
        val form = doc.selectFirst("form#a")!!
        assertEquals(
            listOf("authenticity_token" to "t1", "_method" to "put"),
            ScrapedForm.hiddenFields(form),
        )
    }

    @Test
    fun hiddenFieldsJoinsSeveralFormsInOrder() {
        val fields = ScrapedForm.hiddenFields(doc.selectFirst("form#a")!!, doc.selectFirst("form#b")!!)
        assertEquals(listOf("authenticity_token", "_method", "authenticity_token", "step"), fields.map { it.first })
        assertEquals("t2", fields.toMap()["authenticity_token"])
        assertEquals("t1", fields.distinctBy { it.first }.first().second)
    }

    @Test
    fun optionsReadValueTrimmedLabelAndSelected() {
        val options = ScrapedForm.options(doc.selectFirst("select#s")!!)
        assertEquals(listOf("", "1", "2"), options.map { it.value })
        assertEquals(listOf("Pick", "One", "Two"), options.map { it.label })
        assertEquals(listOf(false, false, true), options.map { it.selected })
        assertEquals("option", options[0].element.tagName())
    }

    @Test
    fun csrfTokenReadsEachMetaShape() {
        assertEquals("tok-1", ScrapedForm.csrfToken(doc))
        assertEquals("a", ScrapedForm.csrfToken(Ksoup.parse("""<meta id="authenticity-token" content="a">""")))
        assertEquals("c", ScrapedForm.csrfToken(Ksoup.parse("""<meta name="csrf-token" content="c">""")))
    }

    @Test
    fun csrfTokenIsNullWithoutMeta() {
        assertNull(ScrapedForm.csrfToken(Ksoup.parse("<p>none</p>")))
        assertTrue(ScrapedForm.hiddenFields(Ksoup.parse("<form></form>").selectFirst("form")!!).isEmpty())
    }
}
