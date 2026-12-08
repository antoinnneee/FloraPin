package com.florapin.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageQualityPolicyTest {
    @Test
    fun v1_grantsPremiumToEveryAccount() {
        val profile = ImageQualityPolicy.profileFor(
            premiumEntitlement = false,
            grantPremiumToAll = true,
        )
        assertEquals(ImageQualityPolicy.premium, profile)
    }

    @Test
    fun nonPremiumAccountUsesStandardProfileWhenGlobalGrantDisabled() {
        val profile = ImageQualityPolicy.profileFor(
            premiumEntitlement = false,
            grantPremiumToAll = false,
        )
        assertEquals(ImageQualityPolicy.standard, profile)
        assertEquals(3_200, profile.maxEdge)
        assertEquals(70, profile.webpQuality)
    }

    @Test
    fun premiumAccountKeepsPremiumProfile() {
        val profile = ImageQualityPolicy.profileFor(
            premiumEntitlement = true,
            grantPremiumToAll = false,
        )
        assertEquals(ImageQualityPolicy.premium, profile)
        assertEquals(4_000, profile.maxEdge)
        assertEquals(90, profile.webpQuality)
    }
}
