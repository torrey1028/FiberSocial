package com.myhobbyislearning.fibersocial.feed.models

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SameUsernameTest {
    @Test
    fun `names that differ only in case match`() {
        assertTrue(sameUsername(Username("Knitter_Alpha"), Username("knitter_alpha")))
    }

    @Test
    fun `different names do not match`() {
        assertFalse(sameUsername(Username("knitter_alpha"), Username("knitter_beta")))
    }

    @Test
    fun `a missing name never matches`() {
        assertFalse(sameUsername(null, Username("knitter_alpha")))
        assertFalse(sameUsername(Username("knitter_alpha"), null))
        assertFalse(sameUsername(null, null))
    }
}
