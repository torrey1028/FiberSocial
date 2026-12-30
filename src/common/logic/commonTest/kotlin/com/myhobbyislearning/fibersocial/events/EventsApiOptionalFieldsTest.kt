package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/**
 * The optional fields of an event: a field the user left empty is not sent, so Ravelry applies
 * its own default instead of getting an empty value.
 */
class EventsApiOptionalFieldsTest {
    private val form = NewEventForm(
        authenticityToken = "FORM_TOKEN",
        creationId = "1",
        countries = emptyList(),
        onlineCategories = emptyList(),
        inPersonCategories = emptyList(),
        estimatedAttendanceOptions = emptyList(),
        timezones = emptyList(),
    )

    private val createdPage = """
        <html><body>
        <form action="/events/new-one" class="medium_form" id="edit_event_71975" method="post">
        <input name="_method" type="hidden" value="put" />
        <input name="authenticity_token" type="hidden" value="RESPONSE_TOKEN" />
        <input id="step" name="step" type="hidden" value="venue" />
        <form action="/events/new-one" class="edit_event" id="edit_event_71975" method="post">
        <input name="_method" type="hidden" value="put" />
        <input name="authenticity_token" type="hidden" value="RESPONSE_TOKEN" />
        <input id="event_venue_name" name="event[venue_name]" size="30" type="text" />
        </form>
        </form>
        </body></html>
    """.trimIndent()

    private fun client(handler: suspend (String, String) -> String, status: HttpStatusCode = HttpStatusCode.OK) =
        RavelryApiClient(
            HttpClient(
                inlineMockEngine { request ->
                    val path = request.url.encodedPath
                    val body = request.body.toByteArray().decodeToString()
                    if (path == "/events/new-one") {
                        handler(path, body)
                        respond(
                            "",
                            HttpStatusCode.Found,
                            headersOf(HttpHeaders.Location, "https://www.ravelry.com/events/new-one"),
                        )
                    } else {
                        respond(
                            handler(path, body),
                            status,
                            headersOf("Content-Type", ContentType.Text.Html.toString()),
                        )
                    }
                },
            ) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
            FakeFeedTokenStorage(),
        )

    private fun String.params() = replace("+", "%20").parseUrlEncodedParameters()

    @Test
    fun `an in-person event with only the required fields sends no optional parameter`() = runTest {
        val bodies = requestRecorder<Pair<String, String>>()
        val api = client({ path, body -> bodies.add(path to body); createdPage })

        api.createEvent(
            form,
            NewEventInput(
                groupId = GroupId(5L),
                name = "Bare",
                online = false,
                categoryId = null,
                startDate = "2026-07-20",
                startTime = "04:00 PM",
            ),
        )

        val create = bodies[0].second.params()
        assertEquals("Bare", create["event[name]"])
        assertEquals("1", create["event[event_setting_id]"])
        for (key in listOf(
            "event[in_person_event_type_id]", "event[estimated_attendance]", "event[country_id]",
            "event[state_id]", "event[city]", "event[url]", "event[end_date]", "event[end_time]",
            "event[description]", "event[editor_list]",
        )) {
            assertNull(create[key], key)
        }
        // The venue step replays the hidden fields and adds nothing for the empty fields.
        val venue = bodies[1].second.params()
        assertEquals("venue", venue["step"])
        for (key in listOf(
            "event[venue_name]", "event[country_id]", "event[state_id]", "event[city]", "event[address]",
        )) {
            assertNull(venue[key], key)
        }
    }

    @Test
    fun `an online event with only the required fields sends no optional parameter`() = runTest {
        val bodies = requestRecorder<String>()
        val api = client({ _, body -> bodies.add(body); createdPage })

        api.createEvent(
            form,
            NewEventInput(
                groupId = GroupId(5L),
                name = "Bare online",
                online = true,
                categoryId = null,
                startDate = "2026-07-20",
                startTime = "04:00 PM",
            ),
        )

        val create = bodies[0].params()
        assertEquals("2", create["event[event_setting_id]"])
        for (key in listOf(
            "event[online_event_type_id]", "event[start_timezone]", "event[end_timezone]",
        )) {
            assertNull(create[key], key)
        }
    }

    @Test
    fun `blank optional text fields are not sent and filled ones are`() = runTest {
        val bodies = requestRecorder<String>()
        val api = client({ _, body -> bodies.add(body); createdPage })
        val blank = NewEventInput(
            groupId = GroupId(5L),
            name = "Text",
            online = true,
            categoryId = 16L,
            startDate = "2026-07-20",
            startTime = "04:00 PM",
            url = "  ",
            endDate = " ",
            endTime = "",
            description = " ",
            editorList = "  ",
        )

        api.createEvent(form, blank)
        api.createEvent(
            form,
            blank.copy(
                url = "https://example.com",
                endDate = "2026-07-21",
                endTime = "05:00 PM",
                description = "Bring yarn",
                editorList = "knitter",
            ),
        )

        val empty = bodies[0].params()
        for (key in listOf(
            "event[url]", "event[end_date]", "event[end_time]", "event[description]", "event[editor_list]",
        )) {
            assertNull(empty[key], key)
        }
        val filled = bodies[1].params()
        assertEquals("https://example.com", filled["event[url]"])
        assertEquals("2026-07-21", filled["event[end_date]"])
        assertEquals("05:00 PM", filled["event[end_time]"])
        assertEquals("Bring yarn", filled["event[description]"])
        assertEquals("knitter", filled["event[editor_list]"])
    }

    @Test
    fun `a state option with no label or no number is left out of the list`() = runTest {
        val api = client({ _, _ ->
            "Element.update(\"state_options\", \"\\u003Cselect\\u003E" +
                "\\u003Coption value=\\\"11\\\"\\u003E\\u003C/option\\u003E" +
                "\\u003Coption value=\\\"abc\\\"\\u003EBroken\\u003C/option\\u003E" +
                "\\u003Coption value=\\\"12\\\"\\u003EOhio\\u003C/option\\u003E" +
                "\\u003C/select\\u003E\");"
        })

        assertEquals(listOf(EventState(12L, "Ohio")), api.getStatesForCountry(229L, "T"))
    }

    @Test
    fun `an attendance change that answers 200 is accepted and any other success status is not`() = runTest {
        assertEquals(true, client({ _, _ -> "ok" }).setEventAttendance("e", true, "t"))
        assertEquals(
            false,
            client({ _, _ -> "ok" }, HttpStatusCode.NoContent).setEventAttendance("e", true, "t"),
        )
    }
}
