package com.myhobbyislearning.fibersocial.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The branches of [FlagPostFormParser] that the fixture-based tests leave out. */
class FlagPostFormParserEdgesTest {
    private val base = "https://www.ravelry.com"

    private fun parse(form: String) = FlagPostFormParser.parse(7L, base, "<html><body>$form</body></html>")

    private fun select(name: String = "flag[code]", options: String = """<option value="spam">Spam</option>""") =
        """<select name="$name">$options</select>"""

    @Test
    fun `a form with an empty action is skipped`() {
        assertNull(parse("""<form action=" ">${select()}</form>"""))
    }

    @Test
    fun `a named submit button is sent and one without a value is not`() {
        val withValue = parse("""<form action="/f">${select()}<input type="submit" name="commit" value="Flag"></form>""")
        assertEquals("Flag", withValue?.fields?.get("commit"))
        val noValue = parse("""<form action="/f">${select()}<input type="submit" name="commit"></form>""")
        assertNull(noValue?.fields?.get("commit"))
    }

    @Test
    fun `select options without a value are dropped and a missing label falls back to the value`() {
        val form = parse(
            """<form action="/f">${select(options = """<option value="">Pick</option><option value="spam"></option>
            <optgroup label=" Staff "><option value="abuse">Abuse</option></optgroup>""")}</form>""",
        )
        assertEquals(
            listOf(FlagReason("spam", "spam"), FlagReason("abuse", "Abuse", "Staff")),
            form?.reasons,
        )
    }

    @Test
    fun `a select with no name is not a reason control`() {
        assertNull(parse("""<form action="/f"><select><option value="spam">Spam</option></select></form>"""))
    }

    @Test
    fun `radio reasons take their label from for or from a wrapping label or else their value`() {
        val form = parse(
            """<form action="/f"><fieldset><legend> Moderators </legend>
            <input type="radio" name="flag[id]" id="a" value="1" checked><label for="a">First</label>
            <label><input type="radio" name="flag[id]" value="2"> Second </label>
            <input type="radio" name="flag[id]" value="3">
            <input type="radio" name="flag[id]" value=" ">
            <input type="radio" value="9"></fieldset></form>""",
        )
        assertEquals(
            listOf(
                FlagReason("1", "First", "Moderators"),
                FlagReason("2", "Second", "Moderators"),
                FlagReason("3", "3", "Moderators"),
            ),
            form?.reasons,
        )
        assertEquals("1", form?.defaultReasonId)
    }

    @Test
    fun `a radio with an empty label element and no fieldset has no group`() {
        val form = parse(
            """<form action="/f"><input type="radio" name="flag[id]" id="a" value="1"><label for="a"> </label></form>""",
        )
        assertEquals(listOf(FlagReason("1", "1", null)), form?.reasons)
        assertNull(form?.defaultReasonId)
    }

    @Test
    fun `the option a select pre-selects is the default and an empty one is not`() {
        val chosen = parse(
            """<form action="/f">${select(options = """<option value="a">A</option>
            <option value="b" selected>B</option>""")}</form>""",
        )
        assertEquals("b", chosen?.defaultReasonId)
        val none = parse("""<form action="/f">${select(options = """<option value="a">A</option>""")}</form>""")
        assertNull(none?.defaultReasonId)
    }

    @Test
    fun `a reason-shaped name wins over a larger control and a larger one wins otherwise`() {
        val named = parse(
            """<form action="/f">${select("flag[kind]", """<option value="1">1</option><option value="2">2</option>""")}
            ${select("flag[reason]")}</form>""",
        )
        assertEquals("flag[reason]", named?.reasonFieldName)
        val bigger = parse(
            """<form action="/f">${select("flag[a]")}
            ${select("flag[b]", """<option value="1">1</option><option value="2">2</option>""")}</form>""",
        )
        assertEquals("flag[b]", bigger?.reasonFieldName)
    }

    @Test
    fun `a control named for escalation is not the reason picker`() {
        assertNull(parse("""<form action="/f">${select("flag[escalate]")}</form>"""))
    }

    @Test
    fun `a comment-shaped name beats an earlier textarea and a plain textarea is the fallback`() {
        val named = parse(
            """<form action="/f">${select()}<textarea name="preview"></textarea>
            <input type="text" name="flag[comment]"><input type="text" name=""></form>""",
        )
        assertEquals("flag[comment]", named?.commentFieldName)
        val plain = parse("""<form action="/f">${select()}<textarea name="first"></textarea></form>""")
        assertEquals("first", plain?.commentFieldName)
        assertNull(parse("""<form action="/f">${select()}</form>""")?.commentFieldName)
    }

    @Test
    fun `an escalate checkbox without a value sends 1`() {
        val form = parse("""<form action="/f">${select()}<input type="checkbox" name="flag[escalate]"></form>""")
        assertEquals(FlagEscalateField("flag[escalate]", "1"), form?.escalateField)
    }

    @Test
    fun `a staff radio carries the other side of its pair as the off value`() {
        val form = parse(
            """<form action="/f">${select()}
            <input type="radio" name="flag[staff]" value="mods"><input type="radio" name="flag[staff]" value="staff">
            </form>""",
        )
        assertEquals(FlagEscalateField("flag[staff]", "staff", "mods"), form?.escalateField)
    }

    @Test
    fun `an escalate radio pair with no staff side is no escalate field`() {
        val form = parse(
            """<form action="/f">${select()}
            <input type="radio" name="flag[staff]" value="a"><input type="radio" name="flag[staff]" value="b">
            </form>""",
        )
        assertNull(form?.escalateField)
    }

    @Test
    fun `a staff radio alone has no off value`() {
        val form = parse("""<form action="/f">${select()}<input type="radio" name="flag[staff]" value="staff"></form>""")
        assertEquals(FlagEscalateField("flag[staff]", "staff", null), form?.escalateField)
    }
}
