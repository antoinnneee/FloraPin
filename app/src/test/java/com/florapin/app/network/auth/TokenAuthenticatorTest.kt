package com.florapin.app.network.auth

import com.florapin.app.network.api.AuthApi
import com.florapin.app.network.dto.TokenPair
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/** TokenStore en mémoire pour les tests. */
private class FakeTokenStore(
    private var access: String?,
    private var refresh: String?,
) : TokenStore {
    var expirations = 0
        private set

    override fun accessToken() = access
    override fun refreshToken() = refresh
    override fun save(accessToken: String, refreshToken: String) {
        access = accessToken
        refresh = refreshToken
    }
    override fun clear() {
        access = null
        refresh = null
    }

    override fun expireIfCurrent(expected: SessionAuthorization) {
        if (authorization() == expected) expirations++
        super.expireIfCurrent(expected)
    }
}

class TokenAuthenticatorTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun refreshesOn401_thenRetriesWithNewToken() {
        // 1re réponse : 401 (token expiré) ; 2e : 200 après refresh.
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val store = FakeTokenStore(access = "old", refresh = "r1")
        val refresher = object : TokenRefresher {
            override fun refresh(refreshToken: String): RefreshResult {
                assertEquals("r1", refreshToken)
                return RefreshResult.Success(
                    TokenPair(accessToken = "new", refreshToken = "r2"),
                )
            }
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store))
            .authenticator(TokenAuthenticator(store, refresher))
            .build()

        val request = Request.Builder().url(server.url("/api/v1/flowers")).build()
        val response = client.newCall(request).execute()
        response.close()

        assertEquals(200, response.code)

        // 1re requête avec l'ancien token, 2e (rejouée) avec le nouveau.
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("Bearer old", first.getHeader("Authorization"))
        assertEquals("Bearer new", second.getHeader("Authorization"))

        // Le store a été mis à jour par la rotation.
        assertEquals("new", store.accessToken())
        assertEquals("r2", store.refreshToken())
    }

    @Test
    fun clearsTokens_whenServerRejectsRefresh() {
        server.enqueue(MockResponse().setResponseCode(401))

        val store = FakeTokenStore(access = "old", refresh = "r1")
        val refresher = object : TokenRefresher {
            // Le serveur répond 401/403 au refresh : session invalide.
            override fun refresh(refreshToken: String): RefreshResult =
                RefreshResult.Rejected
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store))
            .authenticator(TokenAuthenticator(store, refresher))
            .build()

        val request = Request.Builder().url(server.url("/api/v1/flowers")).build()
        client.newCall(request).execute().close()

        // Refus explicite du serveur : session purgée.
        assertEquals(null, store.accessToken())
        assertEquals(null, store.refreshToken())
        assertEquals(1, store.expirations)
    }

    @Test
    fun keepsTokens_whenRefreshFailsTransiently() {
        server.enqueue(MockResponse().setResponseCode(401))

        val store = FakeTokenStore(access = "old", refresh = "r1")
        val refresher = object : TokenRefresher {
            // Erreur réseau pendant le refresh : on ne sait rien de la session.
            override fun refresh(refreshToken: String): RefreshResult =
                RefreshResult.TransientError
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store))
            .authenticator(TokenAuthenticator(store, refresher))
            .build()

        val request = Request.Builder().url(server.url("/api/v1/flowers")).build()
        val response = client.newCall(request).execute()
        response.close()

        // La requête échoue (401 rendu à l'appelant)…
        assertEquals(401, response.code)
        // … mais l'utilisateur RESTE connecté (I12) : pas de purge des jetons.
        assertEquals("old", store.accessToken())
        assertEquals("r1", store.refreshToken())
        assertEquals(0, store.expirations)
    }

    @Test
    fun temporarilyUnavailableRefreshEndpointKeepsTheSession() {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(503))
        val authApi = Retrofit.Builder()
            .baseUrl(server.url("/api/v1/"))
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(AuthApi::class.java)
        val store = FakeTokenStore(access = "old", refresh = "r1")
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store))
            .authenticator(TokenAuthenticator(store, RetrofitTokenRefresher(authApi)))
            .build()

        val request = Request.Builder().url(server.url("/api/v1/flowers")).build()
        client.newCall(request).execute().use { assertEquals(401, it.code) }
        assertEquals("/api/v1/flowers", server.takeRequest().path)
        assertEquals("/api/v1/auth/refresh", server.takeRequest().path)
        assertEquals(0, store.expirations)
        assertEquals("r1", store.refreshToken())
    }

    @Test
    fun refreshResultDoesNotOverwriteANewerSession() {
        server.enqueue(MockResponse().setResponseCode(401))

        val store = FakeTokenStore(access = "old", refresh = "r1")
        val refresher = object : TokenRefresher {
            override fun refresh(refreshToken: String): RefreshResult {
                store.save("active", "active-refresh")
                return RefreshResult.Success(TokenPair("outdated", "outdated-refresh"))
            }
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store))
            .authenticator(TokenAuthenticator(store, refresher))
            .build()

        val request = Request.Builder().url(server.url("/api/v1/flowers")).build()
        client.newCall(request).execute().use { assertEquals(401, it.code) }
        assertEquals("active", store.accessToken())
        assertEquals("active-refresh", store.refreshToken())
    }

    @Test
    fun runBlockingImportIsAvailable() {
        // Garde-fou : la dépendance coroutines de test reste disponible.
        runBlocking { assertEquals(2, 1 + 1) }
    }
}
