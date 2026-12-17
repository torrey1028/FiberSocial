package com.myhobbyislearning.fibersocial.events

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.myhobbyislearning.fibersocial.feed.models.Group
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val FORM = NewEventForm(
    authenticityToken = "t",
    creationId = "c",
    countries = listOf(EventOption(1, "Canada"), EventOption(2, "Iceland")),
    onlineCategories = listOf(EventOption(20, "Livestream")),
    inPersonCategories = listOf(EventOption(11, "Knitting group")),
    estimatedAttendanceOptions = listOf(EventOption(5, "1-10")),
    timezones = listOf("UTC", "Pacific Time"),
)

private val PROVINCES = listOf(EventState(7, "Ontario"))

@RunWith(RobolectricTestRunner::class)
class NewEventScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var backs = 0
    private var countries = mutableListOf<Long>()
    private var submitted = mutableListOf<NewEventInput>()
    private var createdCalls = mutableListOf<String>()
    private lateinit var savedZone: TimeZone

    @Before
    fun pinZone() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(savedZone)

    private fun content(
        state: NewEventState = NewEventState.Ready(form = FORM),
        states: List<EventState> = emptyList(),
    ): @androidx.compose.runtime.Composable () -> Unit = {
        NewEventScreen(
            group = Group(id = 10, name = "KAL Hub", permalink = "kal-hub", forumId = 42),
            state = state,
            statesForCountry = states,
            onBack = { backs++ },
            onCountrySelected = { countries += it },
            onCreate = { submitted += it },
            onCreated = { createdCalls += it },
        )
    }

    private fun setScreen(
        state: NewEventState = NewEventState.Ready(form = FORM),
        states: List<EventState> = emptyList(),
    ) = compose.setContent(content(state, states))

    // ---- helpers driving the form ----

    private fun type(label: String, text: String) {
        compose.onNodeWithText(label).performTextInput(text)
    }

    private fun pick(label: String, option: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.onNodeWithText(option).performClick()
    }

    private fun pickDay(pickerIcon: Int, day: String) {
        compose.onAllNodesWithContentDescription("Pick a date")[pickerIcon].performScrollTo().performClick()
        // Day cells read "Tuesday, December 15, 2026"; the shown month follows the clock.
        val cell = Regex(" $day, \\d{4}$")
        compose.onNode(
            SemanticsMatcher("day $day") { node ->
                SemanticsProperties.Text in node.config &&
                    node.config[SemanticsProperties.Text].any { cell.containsMatchIn(it.text) }
            },
        ).performClick()
        compose.onNodeWithText("OK").performClick()
    }

    /** Confirms the time picker as it opens: 00:00, which the code shows as "12:00 AM". */
    private fun pickTimeDefault(pickerIcon: Int) {
        compose.onAllNodesWithContentDescription("Pick a time")[pickerIcon].performScrollTo().performClick()
        compose.onNodeWithText("OK").performClick()
    }

    private fun fillInPerson() {
        type("Event name", "  Spin night  ")
        pick("Category", "Knitting group")
        pickDay(0, "15")
        pickTimeDefault(0)
        type("Venue name", "Town hall")
        pick("Country", "Iceland")
        type("City", "Reykjavik")
        type("Street address", "1 Main St")
    }

    private fun createButton() = compose.onNodeWithText("Create")

    // ---- canSubmit ----

    @Test
    fun `create is disabled on an empty form`() {
        setScreen()
        createButton().assertIsNotEnabled()
    }

    @Test
    fun `a minimal valid in person form enables create`() {
        setScreen()
        fillInPerson()
        createButton().assertIsEnabled()
    }

    private fun missingOne(skipped: String) {
        setScreen()
        val steps = linkedMapOf<String, () -> Unit>(
            "name" to { type("Event name", "Spin night") },
            "category" to { pick("Category", "Knitting group") },
            "start date" to { pickDay(0, "15") },
            "start time" to { pickTimeDefault(0) },
            "venue" to { type("Venue name", "Town hall") },
            "country" to { pick("Country", "Iceland") },
            "city" to { type("City", "Reykjavik") },
            "address" to { type("Street address", "1 Main St") },
        )
        steps.filterKeys { it != skipped }.values.forEach { it() }
        createButton().assertIsNotEnabled()
        steps.getValue(skipped)()
        createButton().assertIsEnabled()
    }

    @Test
    fun `an in person form without a name keeps create disabled`() = missingOne("name")

    @Test
    fun `an in person form without a category keeps create disabled`() = missingOne("category")

    @Test
    fun `an in person form without a start date keeps create disabled`() = missingOne("start date")

    @Test
    fun `an in person form without a start time keeps create disabled`() = missingOne("start time")

    @Test
    fun `an in person form without a venue keeps create disabled`() = missingOne("venue")

    @Test
    fun `an in person form without a country keeps create disabled`() = missingOne("country")

    @Test
    fun `an in person form without a city keeps create disabled`() = missingOne("city")

    @Test
    fun `an in person form without an address keeps create disabled`() = missingOne("address")

    @Test
    fun `a whitespace only name keeps create disabled`() {
        setScreen()
        fillInPerson()
        createButton().assertIsEnabled()
        compose.onNodeWithText("Event name").performTextReplacement("   ")
        createButton().assertIsNotEnabled()
    }

    @Test
    fun `a country with a state list needs a state before create enables`() {
        setScreen(states = PROVINCES)
        fillInPerson()
        createButton().assertIsNotEnabled()
        pick("State/Region", "Ontario")
        createButton().assertIsEnabled()
    }

    @Test
    fun `picking a country reports it so the state list loads`() {
        setScreen()
        pick("Country", "Canada")
        assertEquals(listOf(1L), countries)
    }

    @Test
    fun `an online form needs only a time zone instead of the venue fields`() {
        setScreen()
        type("Event name", "Make along")
        compose.onNodeWithText("Online").performScrollTo().performClick()
        pick("Category", "Livestream")
        pickDay(0, "15")
        pickTimeDefault(0)
        createButton().assertIsNotEnabled()
        pick("Time zone", "Pacific Time")
        createButton().assertIsEnabled()
    }

    // ---- NewEventInput assembly ----

    @Test
    fun `a full in person form submits every field as the code maps it`() {
        setScreen(states = PROVINCES)
        type("Event name", "  Spin night  ")
        pick("Category", "Knitting group")
        pickDay(0, "15")
        pickTimeDefault(0)
        pickDay(1, "16")
        pickTimeDefault(1)
        type("Venue name", "Town hall")
        pick("Country", "Canada")
        pick("State/Region", "Ontario")
        type("City", "Toronto")
        type("Street address", "1 Main St")
        pick("# of attendees (estimate)", "1-10")
        type("Event URL (optional)", "https://example.com")
        type("Description (optional)", "Bring a wheel")
        type("Other editors (optional)", "ann bob")
        createButton().performClick()

        val input = submitted.single()
        val expectedStart = input.startDate
        assertTrue(Regex("""\d{4}-\d{2}-15""").matches(expectedStart), expectedStart)
        assertTrue(Regex("""\d{4}-\d{2}-16""").matches(input.endDate.orEmpty()), input.endDate)
        assertEquals(
            NewEventInput(
                groupId = 10,
                name = "Spin night",
                online = false,
                categoryId = 11,
                startDate = expectedStart,
                startTime = "12:00 AM",
                endDate = input.endDate,
                endTime = "12:00 AM",
                description = "Bring a wheel",
                url = "https://example.com",
                editorList = "ann bob",
                startTimezone = null,
                endTimezone = null,
                countryId = 1,
                stateId = 7,
                city = "Toronto",
                venueName = "Town hall",
                address = "1 Main St",
                estimatedAttendance = 5,
            ),
            input,
        )
    }

    @Test
    fun `optional fields left empty submit as null`() {
        setScreen()
        fillInPerson()
        createButton().performClick()
        val input = submitted.single()
        assertEquals(null, input.endDate)
        assertEquals(null, input.endTime)
        assertEquals(null, input.description)
        assertEquals(null, input.url)
        assertEquals(null, input.editorList)
        assertEquals(null, input.estimatedAttendance)
        assertEquals(null, input.stateId)
    }

    @Test
    fun `an online form uses one time zone for both ends and drops the venue fields`() {
        setScreen()
        // Fill the in-person venue first, then switch to online: the venue values must not leak.
        type("Venue name", "Town hall")
        type("City", "Reykjavik")
        compose.onNodeWithText("Online").performScrollTo().performClick()
        type("Event name", "Make along")
        pick("Category", "Livestream")
        pickDay(0, "15")
        pickTimeDefault(0)
        pick("Time zone", "Pacific Time")
        createButton().performClick()

        val input = submitted.single()
        assertEquals(true, input.online)
        assertEquals(20L, input.categoryId)
        assertEquals("Pacific Time", input.startTimezone)
        assertEquals("Pacific Time", input.endTimezone)
        assertEquals(null, input.countryId)
        assertEquals(null, input.stateId)
        assertEquals(null, input.city)
        assertEquals(null, input.venueName)
        assertEquals(null, input.address)
        assertEquals(null, input.estimatedAttendance)
    }

    // ---- date and time conversion ----

    @Test
    fun `the picked date is the calendar day tapped whatever the device zone`() {
        // The picker returns UTC midnight; the screen converts it in UTC, never the device
        // zone. Los Angeles (set in the rule) is behind UTC; a conversion in the device zone
        // would show the day before.
        setScreen()
        pickDay(0, "15")
        fillRest()
        createButton().performClick()
        assertTrue(Regex("""\d{4}-\d{2}-15""").matches(submitted.single().startDate))
    }

    @Test
    fun `the picked date is the calendar day tapped in a zone ahead of UTC`() {
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
        setScreen()
        pickDay(0, "15")
        fillRest()
        createButton().performClick()
        assertTrue(Regex("""\d{4}-\d{2}-15""").matches(submitted.single().startDate))
    }

    private fun fillRest() {
        type("Event name", "x")
        pick("Category", "Knitting group")
        pickTimeDefault(0)
        type("Venue name", "v")
        pick("Country", "Iceland")
        type("City", "c")
        type("Street address", "a")
    }

    /** Opens the start time picker, runs [pick] inside it, then confirms. */
    private fun startTimeAfter(pick: () -> Unit) {
        setScreen()
        compose.onAllNodesWithContentDescription("Pick a time")[0].performScrollTo().performClick()
        pick()
        compose.onNodeWithText("OK").performClick()
    }

    private fun assertStartTime(expected: String, pick: () -> Unit) {
        startTimeAfter(pick)
        compose.onNodeWithText(expected).assertExists()
    }

    @Test
    fun `midnight shows as twelve AM`() {
        assertStartTime("12:00 AM") { }
    }

    @Test
    fun `noon shows as twelve PM`() {
        assertStartTime("12:00 PM") { compose.onNodeWithText("PM").performClick() }
    }

    @Test
    fun `three in the afternoon shows as 03 PM with a padded hour`() {
        assertStartTime("03:00 PM") {
            compose.onNodeWithText("PM").performClick()
            compose.onNodeWithContentDescription("3 o'clock").performClick()
        }
    }

    @Test
    fun `nine in the morning shows as 09 AM with a padded hour`() {
        assertStartTime("09:00 AM") { compose.onNodeWithContentDescription("9 o'clock").performClick() }
    }

    // ---- discard confirmation ----

    @Test
    fun `back with an empty form leaves at once`() {
        setScreen()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
        compose.onNodeWithText("Discard this event?").assertDoesNotExist()
    }

    @Test
    fun `back with progress asks before discarding`() {
        setScreen()
        type("Event name", "Spin night")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard this event?").assertExists()
        assertEquals(0, backs)
    }

    @Test
    fun `system back with progress also asks first`() {
        setScreen()
        type("City", "Reykjavik")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Discard this event?").assertExists()
        assertEquals(0, backs)
    }

    @Test
    fun `keep editing closes the dialog and leaves the typed text`() {
        setScreen()
        type("Event name", "Spin night")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Discard this event?").assertDoesNotExist()
        assertEquals(0, backs)
        compose.onNodeWithText("Spin night").assertExists()
    }

    @Test
    fun `discard closes the dialog and leaves the screen`() {
        setScreen()
        type("Event name", "Spin night")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Discard this event?").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `a bare setting type toggle is not progress`() {
        setScreen()
        compose.onNodeWithText("Online").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `a whitespace only name is not progress`() {
        setScreen()
        type("Event name", "   ")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    // ---- rotation ----

    @Test
    fun `a rotation keeps the typed fields and the online switch`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent(content())
        type("Event name", "Spin night")
        type("City", "Reykjavik")
        compose.onNodeWithText("Online").performScrollTo().performClick()
        type("Event URL (optional)", "https://example.com")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Spin night").assertExists()
        compose.onNodeWithText("https://example.com").assertExists()
        // Online survived: the venue fields are not on screen, the time zone field is.
        compose.onNodeWithText("Time zone").assertExists()
        compose.onNodeWithText("Venue name").assertDoesNotExist()
    }

    @Test
    fun `a rotation keeps an open discard dialog`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent(content())
        type("Event name", "Spin night")
        compose.onNodeWithContentDescription("Back").performClick()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Discard this event?").assertExists()
    }

    // ---- state variants ----

    @Test
    fun `the loading state shows no create button`() {
        setScreen(state = NewEventState.Loading)
        createButton().assertDoesNotExist()
    }

    @Test
    fun `a created event without a warning navigates into it once`() {
        setScreen(state = NewEventState.Created(permalink = "events/9", venueWarning = null))
        compose.waitForIdle()
        assertEquals(listOf("events/9"), createdCalls)
    }

    @Test
    fun `a created event with a venue warning shows it and waits for OK`() {
        setScreen(state = NewEventState.Created(permalink = "events/9", venueWarning = "No venue"))
        compose.onNodeWithText("No venue").assertExists()
        assertEquals(emptyList(), createdCalls)
        compose.onNodeWithText("OK").performClick()
        assertEquals(listOf("events/9"), createdCalls)
    }

    @Test
    fun `a load error shows its message`() {
        setScreen(state = NewEventState.LoadError("Could not load"))
        compose.onNodeWithText("Could not load").assertExists()
    }
}
