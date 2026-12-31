package com.myhobbyislearning.fibersocial.ui

import com.myhobbyislearning.fibersocial.about.formatAppVersion
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatAppVersionTest {
    @Test fun `release values give the version and build line`() =
        assertEquals("Version 1.2.3 (build 1020300)", formatAppVersion("1.2.3", "1020300"))

    @Test fun `dev build values are shown as they are`() =
        assertEquals("Version 0f3a9c1-dirty (build 1)", formatAppVersion("0f3a9c1-dirty", "1"))
}
