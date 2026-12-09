package com.florapin.app.network.dto

import com.squareup.moshi.JsonClass

/** Réponse de `GET /api/v1/app-version/android`. */
@JsonClass(generateAdapter = true)
data class AppVersionDto(
    val platform: String = "android",
    val latestVersionCode: Int = 0,
    val latestVersionName: String = "",
    val minVersionCode: Int = 0,
    val releaseNotes: String = "",
    val storeUrl: String = "",
    val updatedAt: String? = null,
)
