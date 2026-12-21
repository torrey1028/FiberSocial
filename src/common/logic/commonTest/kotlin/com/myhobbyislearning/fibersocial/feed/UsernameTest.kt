package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.sameUsername
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.profile.UserProfile
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * [Username] is a value class that must read and write the bare string: the Ravelry JSON and every
 * stored value predate it and must decode and re-encode byte-identical.
 */
class UsernameTest {
    private val json = Json

    private fun <T> roundTrip(serializer: kotlinx.serialization.KSerializer<T>, saved: String) {
        assertEquals(saved, json.encodeToString(serializer, json.decodeFromString(serializer, saved)))
    }

    @Test
    fun `saved blocked usernames decode and re-encode byte-identical`() =
        roundTrip(SetSerializer(Username.serializer()), """["zed","Alice","bob"]""")

    @Test
    fun `a stored blocked list is read and written in the same format by the store`() = runTest {
        val backing = FakeKeyValueStore()
        backing.putString("blocked_usernames", """["zed","Alice"]""")
        val store = KeyValueBlockedUsersStore(backing)
        store.load()
        assertEquals(setOf(Username("zed"), Username("Alice")), store.blockedUsernames.value)
        store.block(Username("bob"))
        assertEquals("""["zed","Alice","bob"]""", backing.getString("blocked_usernames"))
    }

    @Test
    fun `Ravelry user JSON keeps a plain string for username`() {
        val saved = """{"username":"Yarnie","small_photo_url":"u","id":7}"""
        val user = json.decodeFromString(RavelryUser.serializer(), saved)
        assertEquals(Username("Yarnie"), user.username)
        assertEquals(saved, json.encodeToString(RavelryUser.serializer(), user))
        assertEquals("7", user.accountKey)
    }

    @Test
    fun `the account key without an id is the lowercased username`() {
        assertEquals("yarnie", RavelryUser(username = Username("Yarnie")).accountKey)
    }

    @Test
    fun `profile JSON keeps a plain string for username`() {
        val saved = """{"id":3,"username":"Yarnie"}"""
        val profile = Json { ignoreUnknownKeys = true }.decodeFromString(UserProfile.serializer(), saved)
        assertEquals(Username("Yarnie"), profile.username)
    }

    @Test
    fun `a username is a different value from other strings and ids`() {
        assertNotEquals<Any>(Username("5"), "5")
        assertNotEquals<Any>(Username("5"), GroupId(5L))
        assertEquals("yarnie", Username("yarnie").toString())
    }

    @Test
    fun `equals is case sensitive but sameUsername and the blocked check ignore case`() {
        assertNotEquals(Username("Yarnie"), Username("yarnie"))
        assertTrue(sameUsername(Username("Yarnie"), Username("yarnie")))
        assertFalse(sameUsername(null, Username("yarnie")))
        assertTrue(setOf(Username("Yarnie")).containsUsername(Username("YARNIE")))
    }

    @Test
    fun `the username builds the paths as the bare string`() {
        assertEquals("/people/Yarnie.json", RavelryEndpoints.person(Username("Yarnie")))
        assertEquals("/projects/Yarnie/list.json", RavelryEndpoints.projectList(Username("Yarnie")))
    }
}
