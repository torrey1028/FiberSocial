package com.myhobbyislearning.fibersocial.feed.html

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageUrlsTest {
    @Test
    fun `https passes through`() {
        assertEquals("https://img.example/a.jpg", safeImageUrl("https://img.example/a.jpg"))
    }

    @Test
    fun `scheme is case insensitive and surrounding whitespace is trimmed`() {
        assertEquals("https://img.example/a.jpg", safeImageUrl("  HTTPS://img.example/a.jpg "))
    }

    @Test
    fun `http is upgraded to https`() {
        assertEquals("https://img.example/a.jpg", safeImageUrl("http://img.example/a.jpg"))
    }

    @Test
    fun `protocol relative gets https`() {
        assertEquals("https://img.example/a.jpg", safeImageUrl("//img.example/a.jpg"))
    }

    @Test
    fun `site relative path resolves against the Ravelry origin`() {
        assertEquals("https://www.ravelry.com/attached/a.jpg", safeImageUrl("/attached/a.jpg"))
    }

    @Test
    fun `other schemes are rejected`() {
        listOf(
            "javascript:alert(1)",
            "data:image/png;base64,AAAA",
            "file:///sdcard/a.jpg",
            "content://media/a.jpg",
            "ftp://img.example/a.jpg",
        ).forEach { assertNull(safeImageUrl(it), it) }
    }

    @Test
    fun `empty null and malformed sources are rejected`() {
        listOf(null, "", "   ", "a.jpg", "img.example/a.jpg", "https://", "http://", "///x", "https:///x")
            .forEach { assertNull(safeImageUrl(it), it.toString()) }
    }
}
