package com.myhobbyislearning.fibersocial

import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.myhobbyislearning.fibersocial.login.AuthAndroidViewModel
import com.myhobbyislearning.fibersocial.notifications.AndroidSessionPlatform
import com.myhobbyislearning.fibersocial.notifications.NotificationPermissionPrompt
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.notifications.launchIfStarted
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AndroidAppHostTest {

    private val app = RuntimeEnvironment.getApplication()
    private var launches = 0
    private var launchResult = true

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().build())
    }

    private fun prompt(sdk: Int = 33) = NotificationPermissionPrompt(app, sdk) {
        launches++
        launchResult
    }

    private fun host(prompt: NotificationPermissionPrompt = prompt()) =
        AndroidAppHost(app, AuthAndroidViewModel(app), prompt)

    private fun states(name: String) =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get().map { it.state }

    @Test
    fun `creating the host does not ask for the permission`() {
        host()

        assertEquals(0, launches)
    }

    @Test
    fun `the permission is asked after login when it is not granted`() = runBlocking {
        host().onAuthenticated(PollCadence.HOURLY)

        assertEquals(1, launches)
    }

    @Test
    fun `the permission is not asked when it is granted`() = runBlocking {
        shadowOf(app).grantPermissions(NotificationPermissionPrompt.PERMISSION)

        host().onAuthenticated(PollCadence.HOURLY)

        assertEquals(0, launches)
    }

    @Test
    fun `the permission is asked once and not again on a later login or launch`() = runBlocking {
        host().onAuthenticated(PollCadence.HOURLY)
        host().onAuthenticated(PollCadence.HOURLY)

        assertEquals(1, launches)
    }

    @Test
    fun `a launch that does not show the dialog does not use up the ask`() = runBlocking {
        launchResult = false
        host().onAuthenticated(PollCadence.HOURLY)
        assertEquals(1, launches)

        launchResult = true
        host().onAuthenticated(PollCadence.HOURLY)
        host().onAuthenticated(PollCadence.HOURLY)

        assertEquals(2, launches)
    }

    @Test
    fun `a rotation before the result does not show a second dialog`() = runBlocking {
        host().onAuthenticated(PollCadence.HOURLY)
        // A new activity builds a new host and prompt and runs onAuthenticated again.
        host(prompt()).onAuthenticated(PollCadence.HOURLY)

        assertEquals(1, launches)
    }

    @Test
    fun `a stopped activity does not launch and a started one does`() {
        val owner = TestLifecycleOwner()
        var launched = 0

        assertEquals(false, launchIfStarted(owner.lifecycle) { launched++ })
        owner.registry.currentState = Lifecycle.State.CREATED
        assertEquals(false, launchIfStarted(owner.lifecycle) { launched++ })
        owner.registry.currentState = Lifecycle.State.STARTED
        assertEquals(true, launchIfStarted(owner.lifecycle) { launched++ })

        assertEquals(1, launched)
    }

    @Test
    fun `the prompt still runs when scheduling the sync fails`() = runBlocking {
        val host = AndroidAppHost(app, AuthAndroidViewModel(app), prompt()) { _, _ ->
            error("schedule failed")
        }

        val failure = runCatching { host.onAuthenticated(PollCadence.HOURLY) }.exceptionOrNull()

        assertEquals("schedule failed", failure?.message)
        assertEquals(1, launches)
    }

    @Test
    fun `the permission is not asked before Android 13`() = runBlocking {
        host(prompt(sdk = 32)).onAuthenticated(PollCadence.HOURLY)

        assertEquals(0, launches)
    }

    @Test
    fun `no sync work is enqueued after logout and login enqueues it again`() = runBlocking {
        val host = host()
        host.onAuthenticated(PollCadence.HOURLY)
        host.runNotificationSync()
        assertEquals(listOf(WorkInfo.State.ENQUEUED), states("event_sync"))

        AndroidSessionPlatform(app).cancelBackgroundSync()

        assertEquals(listOf(WorkInfo.State.CANCELLED), states("event_sync"))
        assertEquals(listOf(WorkInfo.State.CANCELLED), states("event_sync_once"))

        host.onAuthenticated(PollCadence.HOURLY)

        assertEquals(WorkInfo.State.ENQUEUED, states("event_sync").last())
    }

    // --- the permission ask of Join (chat-7d) ----------------------------------------

    @Test
    fun `join asks nothing when notifications are already allowed`() = runBlocking {
        shadowOf(app).grantPermissions(NotificationPermissionPrompt.PERMISSION)
        var asked = 0
        val prompt = NotificationPermissionPrompt(app, 33, launchForResult = { asked++; false }) { true }

        assertEquals(true, host(prompt).ensureNotificationPermission())
        assertEquals(0, asked)
    }

    @Test
    fun `join shows the dialog when the permission is missing and returns the answer`() = runBlocking {
        shadowOf(app).denyPermissions(NotificationPermissionPrompt.PERMISSION)
        var answer = true
        val prompt = NotificationPermissionPrompt(app, 33, launchForResult = { answer }) { true }

        assertEquals(true, host(prompt).ensureNotificationPermission())
        answer = false
        assertEquals(false, host(prompt).ensureNotificationPermission())
    }

    @Test
    fun `below Android 13 notifications are allowed with no dialog`() = runBlocking {
        var asked = 0
        val prompt = NotificationPermissionPrompt(app, 32, launchForResult = { asked++; false }) { true }

        assertEquals(true, host(prompt).ensureNotificationPermission())
        assertEquals(0, asked)
    }
}

private class TestLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry
}
