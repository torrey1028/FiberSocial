package com.myhobbyislearning.fibersocial.notifications

import kotlin.test.Test
import kotlin.test.assertEquals

class ForegroundSyncGateTest {
    private var starts = 0
    private val gate = ForegroundSyncGate { starts++ }

    @Test
    fun `a cold start activation starts nothing until the feed has content`() {
        gate.activated()
        assertEquals(0, starts)
    }

    @Test
    fun `the first content starts the sync that the activation held back`() {
        gate.activated()
        gate.contentShown()
        assertEquals(1, starts)
    }

    @Test
    fun `content with no waiting activation starts nothing`() {
        gate.contentShown()
        assertEquals(0, starts)
    }

    @Test
    fun `an activation after the first content starts at once`() {
        gate.contentShown()
        gate.activated()
        assertEquals(1, starts)
    }

    @Test
    fun `later content signals start nothing again`() {
        gate.activated()
        gate.contentShown()
        gate.contentShown()
        assertEquals(1, starts)
    }

    @Test
    fun `several activations before the content start one sync`() {
        gate.activated()
        gate.activated()
        gate.contentShown()
        assertEquals(1, starts)
    }
}
