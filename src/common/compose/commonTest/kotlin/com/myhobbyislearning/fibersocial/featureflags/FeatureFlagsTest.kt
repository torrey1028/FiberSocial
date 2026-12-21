package com.myhobbyislearning.fibersocial.featureflags

import com.myhobbyislearning.fibersocial.debug.DebugFlags
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pins which flags a release build turns on. */
class FeatureFlagsTest {

    @BeforeTest
    fun setUp() = DebugFlags.initDebugBuild(false)

    @AfterTest
    fun tearDown() = DebugFlags.initDebugBuild(false)

    @Test
    fun `messages are on in a release build`() {
        DebugFlags.initDebugBuild(false)

        assertFalse(DebugFlags.debugToolsAvailable)
        assertTrue(FeatureFlags.messagesEnabled)
    }

    @Test
    fun `messages are on before the platform seeds the build type`() {
        assertTrue(FeatureFlags.messagesEnabled)
    }

    @Test
    fun `messages are on in a debug build`() {
        DebugFlags.initDebugBuild(true)

        assertTrue(FeatureFlags.messagesEnabled)
    }

    @Test
    fun `the activity feed stays off in a release build`() {
        DebugFlags.initDebugBuild(false)

        assertFalse(FeatureFlags.activityFeedEnabled)
    }

    @Test
    fun `the activity feed is on in a debug build`() {
        DebugFlags.initDebugBuild(true)

        assertTrue(FeatureFlags.activityFeedEnabled)
    }
}
