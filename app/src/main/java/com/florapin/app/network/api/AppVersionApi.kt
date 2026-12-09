package com.florapin.app.network.api

import com.florapin.app.network.dto.AppVersionDto
import retrofit2.http.GET

/**
 * Endpoint public de vérification de mise à jour hébergé sur le serveur
 * FloraPin (remplace Google Play In-App Updates). Ne transmet aucune donnée
 * personnelle ni jeton d'authentification.
 */
interface AppVersionApi {
    @GET("app-version/android")
    suspend fun android(): AppVersionDto
}
