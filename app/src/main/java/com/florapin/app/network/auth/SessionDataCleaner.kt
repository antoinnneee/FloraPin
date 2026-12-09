package com.florapin.app.network.auth

/**
 * Purge des données locales liées à une session (fleurs, fichiers images,
 * curseur de sync). Invoqué lors de la suppression du compte. La déconnexion
 * conserve les données dans l'espace privé du compte.
 */
fun interface SessionDataCleaner {
    suspend fun clearLocalData(accountId: String)
}
