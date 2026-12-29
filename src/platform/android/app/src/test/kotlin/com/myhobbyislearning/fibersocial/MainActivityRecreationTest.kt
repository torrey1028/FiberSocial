package com.myhobbyislearning.fibersocial

import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import com.myhobbyislearning.fibersocial.feed.FeedAndroidViewModel
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The notification-permission ask of Join must survive a recreation of [MainActivity]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivityRecreationTest {

    @Before
    fun installKeyStore() = FakeAndroidKeyStore.install()

    private fun askerOf(activity: MainActivity) =
        ViewModelProvider(activity)[FeedAndroidViewModel::class.java].permissionAsker

    private fun answer(activity: MainActivity, granted: Boolean) {
        val started = shadowOf(activity).peekNextStartedActivityForResult()
        assertNotNull(started, "the permission dialog was launched")
        val result = Intent()
            .putExtra(
                ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS,
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
            )
            .putExtra(
                ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS,
                intArrayOf(
                    if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED,
                ),
            )
        activity.activityResultRegistry.dispatchResult(
            started.requestCode,
            android.app.Activity.RESULT_OK,
            result,
        )
    }

    @Test
    fun `a recreation while the dialog is up keeps the ask and Allow answers it`() = runBlocking {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val first = controller.get()
        val asker = askerOf(first)
        val ask = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }

        controller.recreate()

        val second = controller.get()
        assertSame(asker, askerOf(second))
        assertEquals(true, ask.isActive, "the ask still waits after the recreation")
        answer(second, granted = true)
        assertEquals(true, ask.await())
    }

    @Test
    fun `an activity that finishes while the dialog is up ends the ask with false`() = runBlocking {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val asker = askerOf(controller.get())
        val ask = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }

        controller.get().finish()
        controller.pause().stop().destroy()

        assertEquals(false, ask.await())
    }
}
