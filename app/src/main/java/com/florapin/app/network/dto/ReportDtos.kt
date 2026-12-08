package com.florapin.app.network.dto

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class CreateReportRequest(
    val targetType: String,
    val targetUserId: String? = null,
    val flowerId: String? = null,
    val commentId: String? = null,
    val reason: String,
    val details: String? = null,
    val disclosedContentKey: String? = null,
    val alsoBlock: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ReportCreatedDto(
    val id: String,
    val status: String,
    val createdAt: String,
)
