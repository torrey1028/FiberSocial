package com.myhobbyislearning.fibersocial.storage

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals

class FileDiagStoreTest {
    private val file = File.createTempFile("diag", ".log").also { it.delete(); it.deleteOnExit() }

    @Test
    fun `a missing file reads as empty with size 0`() {
        val store = FileDiagStore(file)
        assertEquals(0L, store.size())
        assertEquals("", store.readText())
    }

    @Test
    fun `append adds to the end and replace swaps the whole file`() {
        val store = FileDiagStore(file)
        store.append("a\n")
        store.append("b\n")
        assertEquals("a\nb\n", store.readText())
        assertEquals(4L, store.size())
        store.replace("c\n")
        assertEquals("c\n", store.readText())
    }
}
