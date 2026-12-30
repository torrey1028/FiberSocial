package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.TestDevice
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class ViewStateTest {
    @Test
    fun `a saved choice reads back by screen and choice`() = runTest {
        val store = KeyValueViewStateStore(FakeKeyValueStore())

        store.save("feed", "show", "unread")

        assertEquals("unread", store.load("feed", "show"))
        assertNull(store.load("feed", "sort"))
        assertNull(store.load("messages", "show"))
    }

    @Test
    fun `a key that is not in the known list is rejected so erase cannot miss it`() = runTest {
        val store = KeyValueViewStateStore(FakeKeyValueStore())

        assertFailsWith<IllegalArgumentException> { store.save("feed", "colour", "blue") }
        assertNull(store.load("feed", "colour"))
    }

    @Test
    fun `the group feed sort is a known key and erase removes it`() = runTest {
        val store = KeyValueViewStateStore(FakeKeyValueStore())
        store.save("feed", "sort", "started")
        assertEquals("started", store.load("feed", "sort"))

        store.clearAccountData()

        assertNull(store.load("feed", "sort"))
    }

    @Test
    fun `the choices of two accounts stay apart`() = runTest {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("feed", "show", "unread")
        device.accounts.detachAccount()

        device.logIn("2")
        assertNull(device.viewState.load("feed", "show"))
        device.viewState.save("feed", "show", "all")
        device.accounts.detachAccount()

        device.logIn("1")
        assertEquals("unread", device.viewState.load("feed", "show"))
    }

    @Test
    fun `the stored value is the option id under the account key`() = runTest {
        val device = TestDevice()
        device.logIn("1")

        device.viewState.save("feed", "show", "unread")

        assertEquals("unread", device.raw(StoreNames.VIEW_STATE).getString("acct:1:feed.show"))
    }

    @Test
    fun `no account selected reads nothing and drops the write`() = runTest {
        val device = TestDevice()

        device.viewState.save("feed", "show", "unread")

        assertNull(device.viewState.load("feed", "show"))
        assertNull(device.raw(StoreNames.VIEW_STATE).getString("feed.show"))
    }

    @Test
    fun `sign out and erase removes the choices of the account only`() = runTest {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("feed", "show", "unread")
        device.accounts.detachAccount()
        device.logIn("2")
        device.viewState.save("feed", "show", "unread")

        device.accountStores.forEach { it.clearAccountData() }

        assertNull(device.viewState.load("feed", "show"))
        device.accounts.detachAccount()
        device.logIn("1")
        assertEquals("unread", device.viewState.load("feed", "show"))
    }

    @Test
    fun `the my posts sort is stored under its own key per account`() = runTest {
        val device = TestDevice()
        device.logIn("1")

        device.viewState.save("myposts", "sort", "started")

        assertEquals("started", device.raw(StoreNames.VIEW_STATE).getString("acct:1:myposts.sort"))
        assertNull(device.viewState.load("feed", "show"))
    }

    @Test
    fun `sign out and erase removes the my posts sort`() = runTest {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("myposts", "sort", "started")

        device.accountStores.forEach { it.clearAccountData() }

        assertNull(device.viewState.load("myposts", "sort"))
    }

    @Test
    fun `the my posts show and group choices are stored under their own keys per account`() = runTest {
        val device = TestDevice()
        device.logIn("1")

        device.viewState.save("myposts", "show", "unread")
        device.viewState.save("myposts", "group", "50798")

        val raw = device.raw(StoreNames.VIEW_STATE)
        assertEquals("unread", raw.getString("acct:1:myposts.show"))
        assertEquals("50798", raw.getString("acct:1:myposts.group"))
        assertNull(device.viewState.load("feed", "show"))
    }

    @Test
    fun `sign out and erase removes the my posts show and group choices`() = runTest {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("myposts", "show", "unread")
        device.viewState.save("myposts", "group", "50798")

        device.accountStores.forEach { it.clearAccountData() }

        assertNull(device.viewState.load("myposts", "show"))
        assertNull(device.viewState.load("myposts", "group"))
    }

    @Test
    fun `the drawer choices are stored under their own keys per account`() = runTest {
        val device = TestDevice()
        device.logIn("1")

        device.viewState.save("drawer", "sort", "name")
        device.viewState.save("drawer", "show", "unread")

        val raw = device.raw(StoreNames.VIEW_STATE)
        assertEquals("name", raw.getString("acct:1:drawer.sort"))
        assertEquals("unread", raw.getString("acct:1:drawer.show"))
        assertNull(device.viewState.load("feed", "show"))
    }

    @Test
    fun `sign out and erase removes the drawer choices`() = runTest {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("drawer", "sort", "name")
        device.viewState.save("drawer", "show", "unread")

        device.accountStores.forEach { it.clearAccountData() }

        assertNull(device.viewState.load("drawer", "sort"))
        assertNull(device.viewState.load("drawer", "show"))
    }
}
