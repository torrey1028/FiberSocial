package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.UnexpectedResponseException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class FormActionResolverTest {

    private val page = "https://www.ravelry.com/forum_posts/555/prepare_flag?x=1#top"

    private fun check(expected: String, action: String, pageUrl: String = page) =
        assertEquals(expected, resolveFormAction(action, pageUrl), "action=$action")

    private fun rejected(action: String, pageUrl: String = page) {
        assertFailsWith<UnexpectedResponseException>("action=$action") { resolveFormAction(action, pageUrl) }
    }

    @Test
    fun `absolute https on a Ravelry host is kept`() {
        check("https://www.ravelry.com/flaggings", "https://www.ravelry.com/flaggings")
        check("https://www.ravelry.com/x?a=b#f", "https://www.ravelry.com/x?a=b#f")
        check("https://ravelry.com/x", "https://ravelry.com/x")
    }

    @Test
    fun `absolute http on a Ravelry host is upgraded to https`() {
        check("https://www.ravelry.com/flaggings", "http://www.ravelry.com/flaggings")
        check("https://www.ravelry.com/x", "http://www.ravelry.com:80/x")
    }

    @Test
    fun `scheme and host are case folded`() {
        check("https://www.ravelry.com/Flag", "HTTPS://WWW.Ravelry.COM/Flag")
        check("https://www.ravelry.com/x", "HtTp://www.ravelry.com/x")
    }

    @Test
    fun `root-relative keeps the host of the page`() {
        check("https://www.ravelry.com/flaggings", "/flaggings")
        check("https://www.ravelry.com/a/c?q=1#f", "/a/b/../c?q=1#f")
        check("https://ravelry.com/x", "/x", "https://ravelry.com/a/b")
    }

    @Test
    fun `protocol-relative becomes https`() {
        check("https://www.ravelry.com/x", "//www.ravelry.com/x")
        check("https://www.ravelry.com/", "//www.ravelry.com")
        rejected("//evil.example/x")
    }

    @Test
    fun `document-relative resolves against the page URL`() {
        check("https://www.ravelry.com/forum_posts/555/flag", "flag")
        check("https://www.ravelry.com/forum_posts/flag", "../flag")
        check("https://www.ravelry.com/flag", "../../flag")
        check("https://www.ravelry.com/flag", "../../../../flag")
        check("https://www.ravelry.com/forum_posts/555/flag", "./flag")
        check("https://www.ravelry.com/forum_posts/555/a/b", "a/./b")
        check("https://www.ravelry.com/forum_posts/555/", ".")
        check("https://www.ravelry.com/forum_posts/", "..")
        check("https://www.ravelry.com/forum_posts/flag", "%2e%2e/flag")
        check("https://ravelry.com/a/z", "z", "https://ravelry.com/a/b")
        check("https://www.ravelry.com/z", "z", "https://www.ravelry.com")
    }

    @Test
    fun `empty action is the page URL without its fragment`() {
        check("https://www.ravelry.com/forum_posts/555/prepare_flag?x=1", "")
        check("https://www.ravelry.com/forum_posts/555/prepare_flag?x=1", "   ")
    }

    @Test
    fun `query-only action keeps the page path and replaces the query`() {
        check("https://www.ravelry.com/forum_posts/555/prepare_flag?q=2", "?q=2")
        check("https://www.ravelry.com/forum_posts/555/prepare_flag?", "?")
    }

    @Test
    fun `fragment-only action keeps the page path and query`() {
        check("https://www.ravelry.com/forum_posts/555/prepare_flag?x=1#frag", "#frag")
    }

    @Test
    fun `query and fragment of a path reference are kept`() {
        check("https://www.ravelry.com/forum_posts/555/flag?a=1&b=2#f", "flag?a=1&b=2#f")
    }

    @Test
    fun `foreign hosts are rejected`() {
        rejected("https://evil.example/x")
        rejected("https://ravelry.com.evil.example/x")
        rejected("https://evilravelry.com/x")
        rejected("https://www.ravelry.com.evil.example/")
        rejected("https://www.ravelry.com./x")
        rejected("https://.ravelry.com/x")
        rejected("http://evil.example/x")
        rejected("https://api.ravelry.com/x")
        rejected("https://forums.ravelry.com/x")
        rejected("https://a.www.ravelry.com/x")
    }

    @Test
    fun `a host that only looks like Ravelry is rejected`() {
        rejected("https://www%2eravelry.com/x")
        rejected("https://www.r\u0430velry.com/x")
        rejected("https://www.ravelry.com/a\tb")
        rejected("https:/\\evil.example")
        rejected("//evil.example\\@www.ravelry.com")
        rejected("http://www.ravelry.com:443/x")
    }

    @Test
    fun `an empty port is accepted`() {
        check("https://www.ravelry.com/x", "https://www.ravelry.com:/x")
    }

    @Test
    fun `userinfo is rejected`() {
        rejected("https://www.ravelry.com@evil.example/")
        rejected("https://evil.example@www.ravelry.com/")
        rejected("https://user:pw@www.ravelry.com/")
    }

    @Test
    fun `other schemes are rejected`() {
        rejected("javascript:alert(1)")
        rejected("JavaScript:alert(1)")
        rejected("data:text/html,x")
        rejected("file:///etc/passwd")
        rejected("ftp://www.ravelry.com/x")
        rejected("mailto:a@ravelry.com")
        rejected("https:www.ravelry.com/x")
    }

    @Test
    fun `malformed actions are rejected`() {
        rejected("https://www.ravelry.com\\@evil.example/")
        rejected("\\\\evil.example\\x")
        rejected("/\\evil.example/x")
        rejected("https://www.ravelry.com/a b")
        rejected("https://www.ravelry.com/a\nb")
        rejected("https://www.ravelry.com:8443/x")
        rejected("https://www.ravelry.com:evil/x")
        rejected("https://")
        rejected("https:///x")
    }

    @Test
    fun `a bad or foreign page URL is rejected for a relative action`() {
        rejected("x", "https://evil.example/a")
        rejected("x", "https://forums.ravelry.com/a")
        rejected("x", "not a url")
        rejected("x", "javascript:x")
    }

    @Test
    fun `the rejection message carries no URL`() {
        val e = assertFailsWith<UnexpectedResponseException> { resolveFormAction("https://evil.example/secret", page) }
        assertFalse(e.message.orEmpty().contains("evil"))
    }
}
