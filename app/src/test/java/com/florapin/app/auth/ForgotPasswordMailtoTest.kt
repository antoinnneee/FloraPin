package com.florapin.app.auth

import com.florapin.app.BuildConfig
import org.junit.Assert.assertTrue
import org.junit.Test

class ForgotPasswordMailtoTest {
    @Test
    fun buildMailtoUri_includesSupportEmailSubjectAndAccountEmail() {
        val uri = buildPasswordResetMailtoUri(
            supportEmail = BuildConfig.SUPPORT_EMAIL,
            accountEmail = "  alice@example.com  ",
        )
        assertTrue(uri.startsWith("mailto:${BuildConfig.SUPPORT_EMAIL}?subject="))
        assertTrue(uri.contains("FloraPin"))
        assertTrue(uri.contains("alice%40example.com"))
    }

    @Test
    fun buildMailtoUri_handlesBlankAccountEmail() {
        val uri = buildPasswordResetMailtoUri(
            supportEmail = BuildConfig.SUPPORT_EMAIL,
            accountEmail = "   ",
        )
        assertTrue(uri.startsWith("mailto:${BuildConfig.SUPPORT_EMAIL}?subject="))
        assertTrue(uri.contains("body="))
    }
}
