package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UserAvatarTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun assertIconFor(user: RavelryUser?) {
        compose.setContent { UserAvatar(user = user, size = 32.dp) }
        compose.onNodeWithTag("AvatarImage").assertDoesNotExist()
        compose.onNodeWithTag("UserAvatarIcon").assertIsDisplayed()
    }

    @Test
    fun `shows the image for an https avatar url`() {
        compose.setContent {
            UserAvatar(RavelryUser(username = Username("yarnie"), avatarUrl = "https://img.example/a.png"), 32.dp)
        }
        compose.onNodeWithTag("AvatarImage").assertIsDisplayed()
        compose.onNodeWithTag("UserAvatarIcon").assertDoesNotExist()
    }

    @Test
    fun `a javascript avatar url shows the account icon`() =
        assertIconFor(RavelryUser(username = Username("yarnie"), avatarUrl = "javascript:alert(1)"))

    @Test
    fun `a file avatar url shows the account icon`() =
        assertIconFor(RavelryUser(username = Username("yarnie"), avatarUrl = "file:///x"))

    @Test
    fun `a missing avatar url shows the account icon`() =
        assertIconFor(RavelryUser(username = Username("yarnie")))

    @Test
    fun `an unknown user shows the account icon`() = assertIconFor(null)
}
