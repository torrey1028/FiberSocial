package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class BackScaffoldTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(onBack: () -> Unit, backEnabled: Boolean = true) {
        compose.setContent {
            BackScaffold(
                title = "My title",
                onBack = onBack,
                backEnabled = backEnabled,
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
        compose.runOnIdle { assertEquals(0, backs) }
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
