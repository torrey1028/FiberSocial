package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class BackToDefaultDestinationTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val groups = listOf("first", "second")

    /** Mirrors the FeedScreen wiring: this handler first, the drawer handler after it. */
    private fun show(
        drawerState: DrawerState = DrawerState(DrawerValue.Closed),
        initialGroup: String? = "second",
        showMessages: Boolean = false,
        showPosts: Boolean = false,
        groupList: List<String> = groups,
    ): () -> Triple<String?, Boolean, Boolean> {
        var group by mutableStateOf(initialGroup)
        var messages by mutableStateOf(showMessages)
        var posts by mutableStateOf(showPosts)
        compose.setContent {
            val default = groupList.firstOrNull()
            BackToDefaultDestination(
                enabled = default != null && drawerState.isClosed &&
                    (messages || posts || group != default),
                onBack = {
                    messages = false
                    posts = false
                    group = default
                },
            )
            CloseDrawerOnBack(drawerState)
        }
        return { Triple(group, messages, posts) }
    }

    private fun pressBack() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun `back on a non-default group goes to the default group`() {
        val state = show(initialGroup = "second")
        pressBack()
        assertEquals(Triple<String?, Boolean, Boolean>("first", false, false), state())
        compose.runOnIdle { assertFalse(compose.activity.isFinishing) }
    }

    @Test
    fun `back on Posts goes to the default group`() {
        val state = show(initialGroup = "first", showPosts = true)
        pressBack()
        assertEquals(Triple<String?, Boolean, Boolean>("first", false, false), state())
        compose.runOnIdle { assertFalse(compose.activity.isFinishing) }
    }

    @Test
    fun `back on Messages goes to the default group`() {
        val state = show(initialGroup = "second", showMessages = true)
        pressBack()
        assertEquals(Triple<String?, Boolean, Boolean>("first", false, false), state())
        compose.runOnIdle { assertFalse(compose.activity.isFinishing) }
    }

    @Test
    fun `back on the default group is not consumed`() {
        show(initialGroup = "first")
        pressBack()
        compose.runOnIdle { assertTrue(compose.activity.isFinishing) }
    }

    @Test
    fun `back with an open drawer closes the drawer and keeps the destination`() {
        val drawerState = DrawerState(DrawerValue.Open)
        val state = show(drawerState = drawerState, initialGroup = "second")
        pressBack()
        assertTrue(drawerState.isClosed)
        assertEquals(Triple<String?, Boolean, Boolean>("second", false, false), state())
        compose.runOnIdle { assertFalse(compose.activity.isFinishing) }
    }

    @Test
    fun `back with no groups is not consumed`() {
        show(initialGroup = null, showPosts = true, groupList = emptyList())
        pressBack()
        compose.runOnIdle { assertTrue(compose.activity.isFinishing) }
    }
}
