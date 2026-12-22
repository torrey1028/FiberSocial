package com.myhobbyislearning.fibersocial.messages

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessageActionSnackbarsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(event: MessageActionEvent, onUndo: (List<Long>) -> Unit = {}) =
        compose.setContent {
            val host = SnackbarHostState()
            MessageActionSnackbars(flowOf(event), host, onUndo)
            SnackbarHost(host)
        }

    @Test
    fun `a save shows Undo and undoing hands back the saved ids`() {
        val undone = mutableListOf<List<Long>>()
        show(MessageActionEvent(MessageActionKind.SAVED, listOf(1, 2)), onUndo = { undone += it })

        compose.onNodeWithText("Conversation saved").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()

        compose.waitForIdle()
        assertEquals(listOf(listOf(1L, 2L)), undone)
    }

    @Test
    fun `a delete says so and has no Undo`() {
        show(MessageActionEvent(MessageActionKind.DELETED))

        compose.onNodeWithText("Conversation deleted").assertIsDisplayed()
        assertEquals(0, count("Undo"))
    }

    @Test
    fun `a failure shows the error text`() {
        show(MessageActionEvent(MessageActionKind.FAILED))

        compose.onNodeWithText("Couldn't update the conversation. Try again.").assertIsDisplayed()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
}
