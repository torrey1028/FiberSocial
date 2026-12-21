package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val LONG_TITLE =
    "A very long title that keeps going well past the width of any phone screen so it must wrap or be cut off"

// Native graphics measures real text; the default mode gives every text a tiny stub size.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackScaffoldTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(
        onBack: () -> Unit,
        backEnabled: Boolean = true,
        title: String = "My title",
        singleLineTitle: Boolean = false,
    ) {
        compose.setContent {
            BackScaffold(
                title = title,
                onBack = onBack,
                backEnabled = backEnabled,
                singleLineTitle = singleLineTitle,
                actions = { TextButton(onClick = {}) { Text("Action") } },
                floatingActionButton = { Text("Fab") },
            ) { padding ->
                Text("Body", modifier = Modifier.padding(padding))
            }
        }
    }

    @Test
    fun `shows the title the actions the button and the body`() {
        show(onBack = {})
        compose.onNodeWithText("My title").assertIsDisplayed()
        compose.onNodeWithText("Action").assertIsDisplayed()
        compose.onNodeWithText("Fab").assertIsDisplayed()
        compose.onNodeWithText("Body").assertIsDisplayed()
    }

    @Test
    fun `tapping the back arrow calls onBack`() {
        var backs = 0
        show(onBack = { backs++ })
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun `system back calls onBack when enabled`() {
        var backs = 0
        show(onBack = { backs++ })
        compose.runOnIdle {
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun `system back does nothing when disabled`() {
        var backs = 0
        show(onBack = { backs++ }, backEnabled = false)
        compose.runOnIdle {
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        // Consumed, not just ignored: an unhandled Back would finish the activity.
        compose.runOnIdle {
            assertEquals(0, backs)
            assertFalse(compose.activity.isFinishing)
        }
    }

    @Test
    fun `a long title stays on one line when singleLineTitle is set`() {
        show(onBack = {}, title = LONG_TITLE, singleLineTitle = true)
        assertEquals(1, titleLineCount())
    }

    @Test
    fun `a long title wraps when singleLineTitle is not set`() {
        // Proves the check above can tell the two apart.
        show(onBack = {}, title = LONG_TITLE)
        assertTrue(titleLineCount() > 1)
    }

    private fun titleLineCount(): Int {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(LONG_TITLE).fetchSemanticsNode().config
            .getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.single().lineCount
    }

    @Test
    fun `the back arrow follows backEnabled`() {
        show(onBack = {}, backEnabled = false)
        compose.onNodeWithContentDescription("Back").assertIsNotEnabled()
    }

    @Test
    fun `the back arrow is enabled by default`() {
        show(onBack = {})
        compose.onNodeWithContentDescription("Back").assertIsEnabled()
    }
}
