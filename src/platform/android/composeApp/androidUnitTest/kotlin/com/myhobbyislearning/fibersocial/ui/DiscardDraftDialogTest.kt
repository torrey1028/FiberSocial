package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.robolectric.shadows.ShadowDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class DiscardDraftDialogTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `dialog shows the title and message it is given`() {
        compose.setContent { DiscardDraftDialog("Discard this thing?", "It will be lost.", {}, {}) }
        compose.onNodeWithText("Discard this thing?").assertIsDisplayed()
        compose.onNodeWithText("It will be lost.").assertIsDisplayed()
    }

    @Test
    fun `Discard and Keep editing call their own callbacks`() {
        var discarded = 0
        var kept = 0
        compose.setContent {
            DiscardDraftDialog("T", "M", onDiscard = { discarded++ }, onKeepEditing = { kept++ })
        }
        compose.onNodeWithText("Keep editing").performClick()
        compose.runOnIdle { assertEquals(0 to 1, discarded to kept) }
        compose.onNodeWithText("Discard").performClick()
        compose.runOnIdle { assertEquals(1 to 1, discarded to kept) }
    }

    @Test
    fun `dismissing the dialog keeps editing and does not discard`() {
        var discarded = 0
        var kept = 0
        compose.setContent {
            DiscardDraftDialog("T", "M", onDiscard = { discarded++ }, onKeepEditing = { kept++ })
        }
        compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
        compose.runOnIdle { assertEquals(0 to 1, discarded to kept) }
    }
}
