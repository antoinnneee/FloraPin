package com.florapin.app.network.auth

import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Sur un 401, tente un refresh des jetons (rotation) puis rejoue la requête avec
 * le nouvel access token. Un refus de refresh invalide la session ; une simple
 * erreur réseau abandonne la requête et laisse la session locale accessible
 * (I12). Limite le nombre de tentatives pour éviter les boucles.
 */
class TokenAuthenticator(
    private val tokenStore: TokenStore,
    private val refresher: TokenRefresher,
) : Authenticator {

    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) return null // déjà retenté

        val failedToken = response.request.header("Authorization")
            ?.removePrefix("Bearer ")
            ?: return null
        val requestAccount = response.request.tag(RequestAccount::class.java)

        synchronized(lock) {
            val session = tokenStore.authorization()
            val refreshToken = session.refresh ?: return null
            if (requestAccount != null && requestAccount.userId != session.userId) return null
            val current = session.access
            // Un autre thread a peut-être déjà rafraîchi : rejouer avec le récent.
            if (current != null && current != failedToken) {
                return retryWith(response, current)
            }

            return when (val result = refresher.refresh(refreshToken)) {
                is RefreshResult.Success -> {
                    val saved = tokenStore.refreshIfCurrent(
                        session,
                        result.tokens.accessToken,
                        result.tokens.refreshToken,
                    )
                    if (saved) retryWith(response, result.tokens.accessToken) else null
                }
                // Refus explicite du serveur : les identifiants réseau ont expiré.
                RefreshResult.Rejected -> {
                    tokenStore.expireIfCurrent(session)
                    null
                }
                // Erreur transitoire (réseau…) : on abandonne la requête mais
                // l'utilisateur reste connecté ; un prochain appel retentera.
                RefreshResult.TransientError -> null
            }
        }
    }

    private fun retryWith(response: Response, accessToken: String): Request =
        response.request.newBuilder()
            .header("Authorization", "Bearer $accessToken")
            .build()

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
