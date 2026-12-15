package com.myhobbyislearning.fibersocial.ui

import org.junit.Test
import org.junit.Assert.assertEquals

class MonogramOfTest {
    @Test fun `plain name uses the first letter in upper case`() = assertEquals("E", monogramOf("example fiber"))
    @Test fun `blank name gives a hash`() = assertEquals("#", monogramOf("   "))
    @Test fun `name with only symbols gives a hash`() = assertEquals("#", monogramOf("~!?"))
    @Test fun `digit is kept`() = assertEquals("4", monogramOf("49ers Knit"))
    @Test fun `leading symbol falls back to the first letter`() = assertEquals("K", monogramOf("[knit] club"))
    @Test fun `single emoji is kept`() = assertEquals("🧶", monogramOf("🧶 Yarn"))
    @Test fun `ZWJ family emoji is kept whole`() = assertEquals("👩‍👩‍👧", monogramOf("👩‍👩‍👧 Crafters"))
    @Test fun `flag is kept whole`() = assertEquals("🇳🇴", monogramOf("🇳🇴 Knitters"))
    @Test fun `skin tone is kept`() = assertEquals("👍🏽", monogramOf("👍🏽 Fans"))
    @Test fun `variation selector is kept`() = assertEquals("❤️", monogramOf("❤️ Love"))
    @Test fun `keycap is not an emoji start, so the digit is used`() = assertEquals("1", monogramOf("1️⃣ First"))
}
