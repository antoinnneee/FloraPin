package com.florapin.app.auth

import org.junit.Assert.assertTrue
import org.junit.Test

class ForgotPasswordMailtoTest {
    @Test
    fun buildMailtoUri_includesSupportEmailSubjectAndAccountEmail() {
        val uri = buildPasswordResetMailtoUri(
            supportEmail = "contact@florapin.pattounecorp.ovh",
            accountEmail = "  alice@example.com  ",
        )
        assertTrue(uri.startsWith("mailto:contact@florapin.pattounecorp.ovh?subject="))
        assertTrue(uri.contains("FloraPin"))
        assertTrue(uri.contains("alice%40example.com"))
    }

    @Test
    fun buildMailtoUri_handlesBlankAccountEmail() {
        val uri = buildPasswordResetMailtoUri(
            supportEmail = "contact@florapin.pattounecorp.ovh",
            accountEmail = "   ",
        )
        assertTrue(uri.startsWith("mailto:contact@florapin.pattounecorp.ovh?subject="))
        assertTrue(uri.contains("body="))
    }
}
