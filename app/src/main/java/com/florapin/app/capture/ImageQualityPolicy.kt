package com.florapin.app.capture

import com.florapin.app.BuildConfig

enum class ImageQualityTier { STANDARD, PREMIUM }

data class ImageEncodingProfile(
    val tier: ImageQualityTier,
    val maxEdge: Int,
    val webpQuality: Int,
)

/** Centralise les profils de qualité photo (Standard et Premium, inclus en V1). */
object ImageQualityPolicy {
    val standard = ImageEncodingProfile(
        tier = ImageQualityTier.STANDARD,
        maxEdge = 3_200,
        webpQuality = 70,
    )
    val premium = ImageEncodingProfile(
        tier = ImageQualityTier.PREMIUM,
        maxEdge = 4_000,
        webpQuality = 90,
    )

    /**
     * En V1 publique, [BuildConfig.PREMIUM_FOR_ALL_V1] offre le profil photo
     * haute qualité à tous les comptes. Plus tard, [premiumEntitlement] viendra
     * directement du compte.
     */
    fun currentProfile(premiumEntitlement: Boolean = false): ImageEncodingProfile =
        profileFor(premiumEntitlement, BuildConfig.PREMIUM_FOR_ALL_V1)

    fun profileFor(
        premiumEntitlement: Boolean,
        grantPremiumToAll: Boolean,
    ): ImageEncodingProfile =
        if (grantPremiumToAll || premiumEntitlement) premium else standard
}
