package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AuthorRowTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `shows the avatar and the username`() {
        compose.setContent {
            AuthorRow(null, "knitter", MaterialTheme.typography.labelMedium, 32.dp)
        }
        compose.onNodeWithTag("AvatarImage").assertIsDisplayed()
        compose.onNodeWithText("knitter", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a missing username reads unknown`() {
        compose.setContent {
            AuthorRow(null, null, MaterialTheme.typography.labelMedium, 32.dp)
        }
        compose.onNodeWithText("@unknown").assertIsDisplayed()
    }

    @Test
    fun `no timestamp shows no time line`() {
        compose.setContent {
            AuthorRow(null, "knitter", MaterialTheme.typography.labelMedium, 32.dp)
        }
        compose.onNodeWithText("ago", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a timestamp shows its relative time`() {
        compose.setContent {
            AuthorRow(null, "knitter", MaterialTheme.typography.labelMedium, 32.dp, timestamp = "2020/01/01 00:00:00 +0000")
        }
        compose.onNodeWithText("w ago", substring = true).assertIsDisplayed()
    }
}
