package com.myhobbyislearning.fibersocial.feed.models

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SameUsernameTest {
    @Test
    fun `names that differ only in case match`() {
        assertTrue(sameUsername("Knitter_Alpha", "knitter_alpha"))
    }

    @Test
    fun `different names do not match`() {
        assertFalse(sameUsername("knitter_alpha", "knitter_beta"))
    }

    @Test
    fun `a missing name never matches`() {
        assertFalse(sameUsername(null, "knitter_alpha"))
        assertFalse(sameUsername("knitter_alpha", null))
        assertFalse(sameUsername(null, null))
    }
}
