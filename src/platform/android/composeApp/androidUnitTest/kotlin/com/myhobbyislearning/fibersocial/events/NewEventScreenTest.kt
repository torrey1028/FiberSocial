package com.myhobbyislearning.fibersocial.events

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    private val countries = mutableListOf<Long>()
    private val submitted = mutableListOf<NewEventInput>()
    private val createdCalls = mutableListOf<String>()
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
    ): @Composable () -> Unit = {
        NewEventScreen(
            group = Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42)),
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

    /**
     * Picks an exact date by typing it in the picker's text input mode. [digits] is
     * `MMddyyyy` (Robolectric pins en-US, so the field reads `MM/dd/yyyy`).
     */
    private fun pickTyped(pickerIcon: Int, digits: String) {
        compose.onAllNodesWithContentDescription("Pick a date")[pickerIcon].performScrollTo().performClick()
        compose.onNodeWithContentDescription("Switch to text input mode").performClick()
        compose.onNodeWithText("Date").performTextInput(digits)
        compose.onNodeWithText("OK").performClick()
    }

    /** Switches the open time picker to its minute dial (the hour click does not) and picks [minute]. */
    private fun chooseMinute(minute: String) {
        compose.onNodeWithText("00").performClick()
        compose.onNodeWithContentDescription("$minute minutes").performClick()
    }

    /** Button label of the time picker at [pickerIcon]: 0 is the start time and 1 the end time. */
    private fun pickerLabel(pickerIcon: Int) = if (pickerIcon == 0) "Pick start time" else "Pick end time"

    /** Opens the time picker at [pickerIcon], runs [choose] inside it, then confirms. */
    private fun pickTime(pickerIcon: Int, choose: () -> Unit) {
        compose.onNodeWithContentDescription(pickerLabel(pickerIcon)).performScrollTo().performClick()
        choose()
        compose.onNodeWithText("OK").performClick()
    }

    /** Confirms the time picker as it opens: 00:00, which the code shows as "12:00 AM". */
    private fun pickTimeDefault(pickerIcon: Int) {
        compose.onNodeWithContentDescription(pickerLabel(pickerIcon)).performScrollTo().performClick()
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
        pickTyped(0, "06152027")
        pickTime(0) {
            compose.onNodeWithContentDescription("9 o'clock").performClick()
        }
        pickTyped(1, "06162027")
        pickTime(1) {
            compose.onNodeWithText("PM").performClick()
            compose.onNodeWithContentDescription("4 o'clock").performClick()
            chooseMinute("35")
        }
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

        assertEquals(
            NewEventInput(
                groupId = GroupId(10),
                name = "Spin night",
                online = false,
                categoryId = 11,
                startDate = "2027-06-15",
                startTime = "09:00 AM",
                endDate = "2027-06-16",
                endTime = "04:35 PM",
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
            submitted.single(),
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
        setScreen(states = PROVINCES)
        // Fill every in-person field first, then switch to online: none of them may leak.
        type("Venue name", "Town hall")
        pick("Country", "Canada")
        pick("State/Region", "Ontario")
        type("City", "Reykjavik")
        type("Street address", "1 Main St")
        pick("# of attendees (estimate)", "1-10")
        compose.onNodeWithText("Online").performScrollTo().performClick()
        type("Event name", "Make along")
        pick("Category", "Livestream")
        pickTyped(0, "06152027")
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

    @Test
    fun `BUG an in person category stays selected after switching to online`() {
        // BUG: categoryId is shared by both category lists and not cleared on the toggle, so the
        // Category field reads blank yet Create is enabled and the in-person id 11 is sent online.
        setScreen()
        pick("Category", "Knitting group")
        compose.onNodeWithText("Online").performScrollTo().performClick()
        compose.onNodeWithText("Knitting group").assertDoesNotExist()
        type("Event name", "Make along")
        pickTyped(0, "06152027")
        pickTimeDefault(0)
        pick("Time zone", "Pacific Time")
        createButton().assertIsEnabled()
        createButton().performClick()

        assertEquals(11L, submitted.single().categoryId)
    }

    @Test
    fun `city venue name and address are sent as typed without trimming`() {
        // Today's behaviour: only the name is trimmed; the other three keep their padding.
        setScreen()
        fillInPerson()
        compose.onNodeWithText("Venue name").performTextReplacement("  Town hall ")
        compose.onNodeWithText("City").performTextReplacement(" Toronto  ")
        compose.onNodeWithText("Street address").performTextReplacement("  1 Main St ")
        createButton().performClick()

        val input = submitted.single()
        assertEquals("  Town hall ", input.venueName)
        assertEquals(" Toronto  ", input.city)
        assertEquals("  1 Main St ", input.address)
    }

    // ---- date and time conversion ----

    private fun assertTypedDate(digits: String, expected: String) {
        setScreen()
        pickTyped(0, digits)
        fillRest()
        createButton().performClick()
        assertEquals(expected, submitted.single().startDate)
    }

    @Test
    fun `the picked date is the date typed whatever the device zone`() {
        // The picker returns UTC midnight; the screen converts it in UTC, never the device
        // zone. Los Angeles (set in the rule) is behind UTC; a conversion in the device zone
        // would show the day before. This is the test that catches that mistake.
        assertTypedDate("06152027", "2027-06-15")
    }

    @Test
    fun `the US daylight saving start date is kept exactly`() {
        assertTypedDate("03142027", "2027-03-14")
    }

    @Test
    fun `the US daylight saving end date is kept exactly`() {
        assertTypedDate("11072027", "2027-11-07")
    }

    @Test
    fun `the picked date is the date typed in a zone ahead of UTC`() {
        // Pins only the ahead-of-UTC path. A device-zone conversion would still pass here
        // (UTC midnight is later the same day in Auckland); the Los Angeles test catches that.
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
        assertTypedDate("06152027", "2027-06-15")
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
        compose.onNodeWithContentDescription("Pick start time").performScrollTo().performClick()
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

    @Test
    fun `one in the afternoon shows as 01 PM`() {
        assertStartTime("01:00 PM") {
            compose.onNodeWithText("PM").performClick()
            compose.onNodeWithContentDescription("1 o'clock").performClick()
        }
    }

    @Test
    fun `eleven at night shows as 11 PM`() {
        assertStartTime("11:00 PM") {
            compose.onNodeWithText("PM").performClick()
            compose.onNodeWithContentDescription("11 o'clock").performClick()
        }
    }

    @Test
    fun `a non zero minute is shown after the hour`() {
        assertStartTime("09:35 AM") {
            compose.onNodeWithContentDescription("9 o'clock").performClick()
            chooseMinute("35")
        }
    }

    @Test
    fun `a single digit minute is padded`() {
        assertStartTime("09:05 AM") {
            compose.onNodeWithContentDescription("9 o'clock").performClick()
            chooseMinute("5")
        }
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

    private fun assertAsksBeforeDiscarding(makeProgress: () -> Unit) {
        setScreen()
        makeProgress()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard this event?").assertExists()
        assertEquals(0, backs)
    }

    @Test
    fun `a picked category is progress`() = assertAsksBeforeDiscarding { pick("Category", "Knitting group") }

    @Test
    fun `a picked date is progress`() = assertAsksBeforeDiscarding { pickTyped(0, "06152027") }

    @Test
    fun `a picked time is progress`() = assertAsksBeforeDiscarding { pickTimeDefault(0) }

    @Test
    fun `an event url is progress`() = assertAsksBeforeDiscarding { type("Event URL (optional)", "https://example.com") }

    @Test
    fun `a description is progress`() = assertAsksBeforeDiscarding { type("Description (optional)", "Bring a wheel") }

    @Test
    fun `an end date is progress`() = assertAsksBeforeDiscarding { pickTyped(1, "06162027") }

    @Test
    fun `an end time is progress`() = assertAsksBeforeDiscarding { pickTimeDefault(1) }

    @Test
    fun `a time zone is progress`() = assertAsksBeforeDiscarding {
        compose.onNodeWithText("Online").performScrollTo().performClick()
        pick("Time zone", "UTC")
    }

    @Test
    fun `a country is progress`() = assertAsksBeforeDiscarding { pick("Country", "Iceland") }

    @Test
    fun `a venue name is progress`() = assertAsksBeforeDiscarding { type("Venue name", "Town hall") }

    @Test
    fun `a street address is progress`() = assertAsksBeforeDiscarding { type("Street address", "1 Main St") }

    @Test
    fun `an attendance estimate is progress`() = assertAsksBeforeDiscarding { pick("# of attendees (estimate)", "1-10") }

    @Test
    fun `other editors are progress`() = assertAsksBeforeDiscarding { type("Other editors (optional)", "someone") }

    // ---- rotation ----

    // StateRestorationTester has no v2 variant yet, so this uses the v1 class with the v2 rule.
    @Test
    fun `a rotation keeps the picked and typed in person fields`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent(content())
        type("Event name", "Spin night")
        pick("Category", "Knitting group")
        pickTyped(0, "06152027")
        pickTime(0) { compose.onNodeWithContentDescription("9 o'clock").performClick() }
        type("City", "Reykjavik")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Spin night").assertExists()
        compose.onNodeWithText("Knitting group").assertExists()
        compose.onNodeWithText("2027-06-15").assertExists()
        compose.onNodeWithText("09:00 AM").assertExists()
        compose.onNodeWithText("Reykjavik").assertExists()
    }

    @Test
    fun `a rotation keeps the online switch and the typed fields`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent(content())
        type("Event name", "Spin night")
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
    fun `an idle form shows no spinner`() {
        setScreen(state = NewEventState.Ready(form = FORM))
        createButton().assertExists()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertDoesNotExist()
    }

    @Test
    fun `sending disables back and the fields and replaces create with a spinner`() {
        setScreen(state = NewEventState.Ready(form = FORM, sending = true))
        compose.onNodeWithContentDescription("Back").assertIsNotEnabled()
        createButton().assertDoesNotExist()
        // The spinner has no description or tag; a progress bar has a range-info semantics.
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertExists()
        compose.onNodeWithText("Event name").assertIsNotEnabled()
        compose.onNodeWithText("City").assertIsNotEnabled()
        compose.onNodeWithText("Category").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(0, backs)
    }

    @Test
    fun `system back while sending is ignored`() {
        setScreen(state = NewEventState.Ready(form = FORM, sending = true))
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(0, backs)
        assertFalse(compose.activity.isFinishing)
        compose.onNodeWithText("Discard this event?").assertDoesNotExist()
    }

    @Test
    fun `a submit error is shown above the form`() {
        setScreen(state = NewEventState.Ready(form = FORM, error = "Name is taken"))
        compose.onNodeWithText("Name is taken").assertExists()
        createButton().assertExists()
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

    @Test
    fun `the start and end time pickers are buttons with their own names`() {
        setScreen()
        for (label in listOf("Pick start time", "Pick end time")) {
            compose.onAllNodesWithContentDescription(label).assertCountEquals(1)
            val config = compose.onNodeWithContentDescription(label).fetchSemanticsNode().config
            assertEquals(Role.Button, config.getOrNull(SemanticsProperties.Role))
            assertTrue(config.contains(SemanticsActions.OnClick))
        }
    }
}
