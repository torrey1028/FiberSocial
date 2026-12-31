package com.myhobbyislearning.fibersocial.app

import kotlin.test.Test
import kotlin.test.assertEquals

class AppForegroundTest {
    @Test
    fun `a return from the background raises the count once`() {
        val start = AppForeground.resumes.value
        // Already in the foreground: a second activation (a dialog closing) is no return.
        AppForeground.set(true)
        assertEquals(start, AppForeground.resumes.value)
        AppForeground.set(false)
        assertEquals(start, AppForeground.resumes.value)
        AppForeground.set(true)
        assertEquals(start + 1, AppForeground.resumes.value)
        AppForeground.set(true)
        assertEquals(start + 1, AppForeground.resumes.value)
    }
}
