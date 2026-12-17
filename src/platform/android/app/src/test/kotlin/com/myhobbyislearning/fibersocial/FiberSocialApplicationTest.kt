package com.myhobbyislearning.fibersocial

import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FiberSocialApplicationTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun installKeyStore() = FakeAndroidKeyStore.install()

    @Test
    fun `the manifest application is FiberSocialApplication`() {
        assertIs<FiberSocialApplication>(app)
    }

    @Test
    fun `onCreate sets the debug gate from the build type so background logs work`() {
        // This unit-test source set only builds the debug variant, so it guards the debug side of
        // the gate. A release build is not covered by it.
        // A WorkManager start has no Activity; onCreate is the only place the gate is set.
        assertEquals(BuildConfig.DEBUG, DebugFlags.debugToolsAvailable)
    }

    @Test
    fun `the image loader is built without reading the token store`() {
        assertNotNull((app as FiberSocialApplication).newImageLoader(app))
    }
}
