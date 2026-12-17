package com.myhobbyislearning.fibersocial.app

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MissingCredentialsTest {

    @Test
    fun bothSetGivesNoWarning() {
        assertNull(missingCredentialsWarning("id", "secret"))
    }

    @Test
    fun blankIdNamesOnlyTheId() {
        val warning = missingCredentialsWarning("", "secret")!!
        assertContains(warning, "RAVELRY_CLIENT_ID is blank")
        assertFalse("RAVELRY_CLIENT_SECRET" in warning)
    }

    @Test
    fun whitespaceSecretCountsAsBlank() {
        val warning = missingCredentialsWarning("id", "  ")!!
        assertContains(warning, "RAVELRY_CLIENT_SECRET is blank")
        assertFalse("RAVELRY_CLIENT_ID" in warning)
    }

    @Test
    fun bothBlankNamesBothWithPluralVerb() {
        assertContains(
            missingCredentialsWarning("", "")!!,
            "RAVELRY_CLIENT_ID and RAVELRY_CLIENT_SECRET are blank",
        )
    }
}
