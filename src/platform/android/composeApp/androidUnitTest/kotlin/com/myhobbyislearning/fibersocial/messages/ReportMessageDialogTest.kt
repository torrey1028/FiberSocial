package com.myhobbyislearning.fibersocial.messages

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.RAVELRY_REPORT_VIOLATION_URL
import com.myhobbyislearning.fibersocial.moderation.reportMessageEmailUri
import com.myhobbyislearning.fibersocial.ui.UiStrings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReportMessageDialogTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val message = Message(
        id = 42,
        subject = "Yarn talk",
        sender = RavelryUser(username = Username("friend")),
    )

    private val opened = mutableListOf<String>()
    private val log = mutableListOf<String>()

    private fun setDialog(sender: Username? = Username("friend")) {
        val target = MessageReportTarget(message, sender, onBlockSender = { log += "block" })
        compose.setContent {
            val handler = object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
            CompositionLocalProvider(LocalUriHandler provides handler) {
                ReportMessageDialog(target = target, onDismiss = { log += "dismiss" })
            }
        }
    }

    @Test
    fun `the dialog offers both report routes and the block option`() {
        setDialog()

        compose.onNodeWithText(UiStrings.REPORT_MESSAGE).assertIsDisplayed()
        compose.onNodeWithText(UiStrings.REPORT_ON_RAVELRY_WEB).assertIsDisplayed()
        compose.onNodeWithText(UiStrings.REPORT_TO_DEVELOPER).assertIsDisplayed()
        compose.onNodeWithTag("ReportAlsoBlockSender")
            .assertIsDisplayed()
            .assertIsOff()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
    }

    @Test
    fun `Report on Ravelry opens the guidelines contact page and blocks nobody`() {
        setDialog()

        compose.onNodeWithTag("ReportOnRavelryWeb").performClick()

        assertEquals(listOf(RAVELRY_REPORT_VIOLATION_URL), opened)
        assertEquals(listOf("dismiss"), log)
    }

    @Test
    fun `Report to app developer opens the message draft`() {
        setDialog()

        compose.onNodeWithTag("ReportToDeveloper").performClick()

        assertEquals(listOf(reportMessageEmailUri(message, Username("friend"))), opened)
        assertEquals(listOf("dismiss"), log)
    }

    @Test
    fun `a ticked block option blocks the sender before the route opens`() {
        setDialog()

        compose.onNodeWithTag("ReportAlsoBlockSender").performClick().assertIsOn()
        compose.onNodeWithTag("ReportToDeveloper").performClick()

        assertEquals(listOf("block", "dismiss"), log)
        assertEquals(1, opened.size)
    }

    @Test
    fun `ticking the block option alone blocks nobody`() {
        setDialog()

        compose.onNodeWithTag("ReportAlsoBlockSender").performClick()

        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun `cancel opens nothing and blocks nobody`() {
        setDialog()

        compose.onNodeWithTag("ReportAlsoBlockSender").performClick()
        compose.onNodeWithText(UiStrings.CANCEL).performClick()

        assertEquals(listOf("dismiss"), log)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `without a known sender there is no block option`() {
        setDialog(sender = null)

        compose.onAllNodesWithTag("ReportAlsoBlockSender").assertCountEquals(0)
        compose.onNodeWithTag("ReportToDeveloper").assertIsDisplayed()
    }
}
