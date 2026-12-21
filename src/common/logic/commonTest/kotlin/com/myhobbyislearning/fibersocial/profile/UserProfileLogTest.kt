package com.myhobbyislearning.fibersocial.profile

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.routingApiClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UserProfileLogTest {
    @AfterTest
    fun tearDown() {
        DebugFlags.resetForTest()
        AppLog.sink = { println(it) }
    }

    @Test
    fun `a failed profile load does not log the username or the raw error in a release build`() =
        runTest(UnconfinedTestDispatcher()) {
            val lines = mutableListOf<String>()
            AppLog.sink = { lines += it }
            DebugFlags.initDebugBuild(false)
            val vm = UserProfileViewModel(routingApiClient { error("no such person invented_knitter") }, this)
            vm.open(Username("invented_knitter"))
            do {
                coroutineContext[Job]!!.children.toList().forEach { it.join() }
            } while (coroutineContext[Job]!!.children.any { it.isActive })
            assertTrue(lines.isNotEmpty(), "the failure is still logged")
            assertTrue(lines.none { it.contains("invented_knitter") }, lines.toString())
        }
}
