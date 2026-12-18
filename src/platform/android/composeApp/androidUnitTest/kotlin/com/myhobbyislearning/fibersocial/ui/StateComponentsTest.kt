package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class StateComponentsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `error state shows the message and Try again calls back`() {
        var retries = 0
        compose.setContent { ErrorState(message = "Something broke", onRetry = { retries++ }) }
        compose.onNodeWithText("Something broke").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun `error state shows no secondary action unless given`() {
        compose.setContent { ErrorState(message = "Something broke", onRetry = {}) }
        compose.onNodeWithText("Open on Ravelry").assertDoesNotExist()
    }

    @Test
    fun `error state shows the secondary action and it calls back`() {
        var opened = 0
        compose.setContent {
            ErrorState(
                message = "Something broke",
                onRetry = {},
                secondaryAction = { TextButton(onClick = { opened++ }) { Text("Open on Ravelry") } },
            )
        }
        compose.onNodeWithText("Open on Ravelry").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun `loading box shows a spinner`() {
        compose.setContent { LoadingBox() }
        compose.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate))
            .assertIsDisplayed()
    }

    @Test
    fun `empty state column shows its content`() {
        compose.setContent { EmptyStateColumn { Text("Nothing here") } }
        compose.onNodeWithText("Nothing here").assertIsDisplayed()
    }

}
