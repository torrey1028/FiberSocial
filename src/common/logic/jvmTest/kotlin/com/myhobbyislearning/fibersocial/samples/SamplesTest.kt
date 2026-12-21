package com.myhobbyislearning.fibersocial.samples

import com.myhobbyislearning.fibersocial.events.EVENT_PAGE_HTML
import com.myhobbyislearning.fibersocial.events.EVENT_PEOPLE_HTML
import com.myhobbyislearning.fibersocial.events.EventCreateResponseParser
import com.myhobbyislearning.fibersocial.events.EventCreateResult
import com.myhobbyislearning.fibersocial.events.GROUP_PAGE_HTML
import com.myhobbyislearning.fibersocial.events.GroupEventsParser
import com.myhobbyislearning.fibersocial.events.NewEventFormParser
import com.myhobbyislearning.fibersocial.events.SAVED_EVENTS_HTML
import com.myhobbyislearning.fibersocial.feed.GROUP_ACTIVITY_PAGE_HTML
import com.myhobbyislearning.fibersocial.feed.html.COMPLEX_POST_HTML
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Keeps the Kotlin string fixtures in sync with the captures in `docs/samples/` (PAR-F14,
 * issue #579) and exercises the samples that have no fixture. Gradle runs `jvmTest` with
 * the module directory (`src/common/logic`) as the working directory. Both sides of each
 * comparison are normalised first (CRLF to LF, leading and trailing whitespace trimmed), so
 * line endings and a final newline do not count as drift.
 */
class SamplesTest {
    private fun sample(name: String): String {
        val file = File("../../../docs/samples/$name")
        assertTrue(file.isFile, "missing sample ${file.absolutePath}")
        return file.readText().normalise()
    }

    private fun String.normalise(): String = replace("\r\n", "\n").trim()

    private fun assertSynced(name: String, fixture: String) =
        assertEquals(sample(name), fixture.normalise(), "fixture for docs/samples/$name drifted from the sample")

    @Test fun `complex post fixture matches its sample`() = assertSynced("complex_post.html", COMPLEX_POST_HTML)

    @Test fun `event page fixture matches its sample`() = assertSynced("event_page.html", EVENT_PAGE_HTML)

    @Test fun `event people fixture matches its sample`() = assertSynced("event_people.html", EVENT_PEOPLE_HTML)

    @Test fun `group activity fixture matches its sample`() =
        assertSynced("group_activity_page.html", GROUP_ACTIVITY_PAGE_HTML)

    @Test fun `group page fixture matches its sample`() = assertSynced("group_page_events.html", GROUP_PAGE_HTML)

    @Test fun `saved events fixture matches its sample`() = assertSynced("saved_events.html", SAVED_EVENTS_HTML)

    @Test
    fun `new event form sample parses into a form`() {
        val form = assertNotNull(NewEventFormParser.parse(sample("new_event_form.html")))
        assertEquals("FAKE_TOKEN_abc123==", form.authenticityToken)
        assertEquals("999999", form.creationId)
        // The country list repeats a quick-pick shortlist; the parser removes duplicates.
        assertEquals(form.countries.map { it.id }.distinct(), form.countries.map { it.id })
        assertTrue(form.countries.isNotEmpty())
        assertTrue(form.timezones.isNotEmpty())
    }

    @Test
    fun `event create response sample parses into a success with a venue form`() {
        val result = assertIs<EventCreateResult.Success>(
            EventCreateResponseParser.parse(sample("event_create_response.html")),
        )
        assertEquals("another-test-event", result.permalink)
        assertNotNull(result.venueForm)
    }

    @Test
    fun `moderator tools sample marks the viewer as a moderator`() {
        assertTrue(GroupEventsParser.parseIsModerator(sample("group_page_moderator_tools.html")))
        // The saved-events page has no moderator marker.
        assertFalse(GroupEventsParser.parseIsModerator(sample("saved_events.html")))
    }
}
