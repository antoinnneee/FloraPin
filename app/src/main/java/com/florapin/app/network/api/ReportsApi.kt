package com.florapin.app.network.api

import com.florapin.app.network.dto.CreateReportRequest
import com.florapin.app.network.dto.ReportCreatedDto
import retrofit2.http.Body
import retrofit2.http.POST

interface ReportsApi {
    @POST("reports")
    suspend fun create(@Body body: CreateReportRequest): ReportCreatedDto
}
