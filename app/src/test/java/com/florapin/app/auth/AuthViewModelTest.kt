package com.florapin.app.auth

import com.florapin.app.network.api.AuthApi
import com.florapin.app.network.api.CryptoApi
import com.florapin.app.network.auth.SessionManager
import com.florapin.app.network.auth.TokenStore
import com.florapin.app.network.auth.OfflineLoginProfile
import com.florapin.app.network.dto.AuthResponse
import com.florapin.app.network.dto.DeleteAccountRequest
import com.florapin.app.network.dto.ForgotPasswordRequest
import com.florapin.app.network.dto.LoginRequest
import com.florapin.app.network.dto.RefreshRequest
import com.florapin.app.network.dto.RegisterRequest
import com.florapin.app.network.dto.ResetPasswordRequest
import com.florapin.app.network.dto.TokenPair
import com.florapin.app.network.dto.UserDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.Response
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException

private class MemTokenStore : TokenStore {
    private var a: String? = null
    private var r: String? = null
    private var uid: String? = null
    private var name: String? = null
    private var offlineEmail: String? = null
    private var offlinePassword: String? = null
    private var offlineProfile: OfflineLoginProfile? = null
    override fun accessToken() = a
    override fun refreshToken() = r
    override fun userId() = uid
    override fun saveUserId(userId: String) { uid = userId }
    override fun displayName() = name
    override fun saveDisplayName(displayName: String) { name = displayName }
    override fun save(accessToken: String, refreshToken: String) {
        a = accessToken; r = refreshToken
    }
    override fun clear() { a = null; r = null; uid = null; name = null }
    override fun saveOfflineLogin(
        email: String,
        password: String,
        profile: OfflineLoginProfile,
    ) {
        offlineEmail = email.trim().lowercase()
        offlinePassword = password
        offlineProfile = profile
    }
    override fun offlineLogin(email: String, password: String): OfflineLoginProfile? =
        offlineProfile?.takeIf {
            offlineEmail == email.trim().lowercase() && offlinePassword == password
        }
    override fun updateOfflinePassword(password: String) { offlinePassword = password }
    override fun clearOfflineLogin() {
        offlineEmail = null; offlinePassword = null; offlineProfile = null
    }
}

private val USER = UserDto("u1", "a@b.c", "Alice", "2026-06-21T09:00:00Z")

private class FakeAuthApi(
    private val failLogin: Boolean = false,
    private val failLoginOffline: Boolean = false,
    private val loginHttpStatus: Int? = null,
) : AuthApi {
    override suspend fun register(body: RegisterRequest): AuthResponse =
        AuthResponse(USER, "acc", "ref")
    override suspend fun login(body: LoginRequest): AuthResponse {
        if (failLoginOffline) throw IOException("offline")
        if (failLogin) {
            throw HttpException(Response.error<AuthResponse>(401, "".toResponseBody()))
        }
        loginHttpStatus?.let { throw HttpException(Response.error<AuthResponse>(it, "".toResponseBody())) }
        return AuthResponse(USER, "acc", "ref")
    }
    override suspend fun refresh(body: RefreshRequest): TokenPair = TokenPair("a", "r")
    override suspend fun logout(body: RefreshRequest): Response<Unit> =
        Response.success(null)
    override suspend fun me(): UserDto = USER
    override suspend fun deleteAccount(body: DeleteAccountRequest): Response<Unit> =
        Response.success(null)
    override suspend fun forgotPassword(body: ForgotPasswordRequest): Response<Unit> =
        Response.success(null)
    override suspend fun resetPassword(body: ResetPasswordRequest): Response<Unit> =
        Response.success(null)
    override suspend fun requestEmailVerification(): Response<Unit> = Response.success(null)
    override suspend fun verifyEmail(body: com.florapin.app.network.dto.VerifyEmailRequest): Response<Unit> =
        Response.success(null)
    override suspend fun changeEmail(body: com.florapin.app.network.dto.ChangeEmailRequest): UserDto = USER
    override suspend fun updateProfile(body: com.florapin.app.network.dto.UpdateProfileRequest): UserDto = USER
    override suspend fun uploadAvatar(file: okhttp3.MultipartBody.Part): UserDto = USER
    override suspend fun changePassword(
        body: com.florapin.app.network.dto.ChangePasswordRequest,
    ): TokenPair = TokenPair("a", "r")
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(failLogin: Boolean = false): AuthViewModel {
        val session = SessionManager(FakeAuthApi(failLogin), MemTokenStore())
        return AuthViewModel(session)
    }

    @Test
    fun login_success_emitsSuccess() = runTest {
        val vm = viewModel()
        vm.login("a@b.c", "password")
        assertEquals(AuthUiState.Loading, vm.state.value)

        advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state is AuthUiState.Success)
        assertEquals("Alice", (state as AuthUiState.Success).user.displayName)
    }

    @Test
    fun login_failure_emitsError() = runTest {
        val vm = viewModel(failLogin = true)
        vm.login("a@b.c", "bad")
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(state is AuthUiState.Error)
        assertEquals("Identifiants invalides.", (state as AuthUiState.Error).message)
    }

    @Test
    fun register_success_emitsSuccess() = runTest {
        val vm = viewModel()
        vm.register("a@b.c", "password", "Alice")
        advanceUntilIdle()
        assertTrue(vm.state.value is AuthUiState.Success)
    }

    @Test
    fun login_persistsUserIdAndDisplayName() = runTest {
        val store = MemTokenStore()
        val session = SessionManager(FakeAuthApi(), store)
        session.login("a@b.c", "password")

        assertEquals("u1", store.userId())
        assertEquals("Alice", store.displayName())
    }

    @Test
    fun register_persistsDisplayName() = runTest {
        val store = MemTokenStore()
        val session = SessionManager(FakeAuthApi(), store)
        session.register("a@b.c", "password", "Alice")

        assertEquals("Alice", store.displayName())
    }

    @Test
    fun fetchCurrentUser_refreshesPersistedProfile() = runTest {
        val store = MemTokenStore()
        val session = SessionManager(FakeAuthApi(), store)

        val user = session.fetchCurrentUser()

        assertEquals("Alice", user.displayName)
        assertEquals("u1", store.userId())
        assertEquals("Alice", store.displayName())
    }

    @Test
    fun logout_clearsDisplayName() = runTest {
        val store = MemTokenStore()
        SessionManager(FakeAuthApi(), store).login("a@b.c", "password")
        assertEquals("Alice", store.displayName())

        SessionManager(FakeAuthApi(), store).logout()
        assertEquals(null, store.displayName())
    }

    @Test
    fun logout_clearsTokens_andInvokesCallback() = runTest {
        val store = MemTokenStore().apply { save("acc", "ref") }
        val vm = AuthViewModel(SessionManager(FakeAuthApi(), store))

        var done = false
        vm.logout { done = true }
        advanceUntilIdle()

        assertTrue(done)
        assertEquals(null, store.refreshToken())
        assertEquals(AuthUiState.Idle, vm.state.value)
    }

    /**
     * Le logout efface les jetons mais CONSERVE les données locales : les photos
     * de base restent sur l'appareil (synchronisation optionnelle).
     */
    @Test
    fun logout_keepsLocalDataOnDevice() = runTest {
        val store = MemTokenStore().apply { save("acc", "ref") }
        var cleared = false
        val cleaner = com.florapin.app.network.auth.SessionDataCleaner { cleared = true }
        val session = SessionManager(FakeAuthApi(), store, cleaner)

        AuthViewModel(session).logout { }
        advanceUntilIdle()

        assertEquals(null, store.refreshToken())
        assertFalse(cleared)
    }

    @Test
    fun login_offline_acceptsOnlyLastSuccessfulPassword() = runTest {
        val store = MemTokenStore()
        SessionManager(FakeAuthApi(), store).login("a@b.c", "last-password")
        SessionManager(FakeAuthApi(), store).logout()

        val offlineSession = SessionManager(FakeAuthApi(failLoginOffline = true), store)
        val user = offlineSession.login("A@B.C", "last-password")
        assertEquals("u1", store.userId())
        assertEquals(null, store.refreshToken())

        assertEquals("u1", user.id)
        assertEquals("Alice", user.displayName)
        assertTrue(runCatching {
            offlineSession.login("a@b.c", "wrong-password")
        }.exceptionOrNull() is IOException)
    }

    @Test
    fun serverOutageAfterExpiryStillOpensTheRememberedAccount() = runTest {
        val store = MemTokenStore()
        SessionManager(FakeAuthApi(), store).login(USER.email, "known-password")
        store.expireIfCurrent(store.authorization())
        val session = SessionManager(FakeAuthApi(loginHttpStatus = 503), store)
        val vm = AuthViewModel(session)

        vm.login(USER.email, "known-password")
        advanceUntilIdle()

        assertEquals(AuthUiState.Success(USER), vm.state.value)
        assertEquals(USER.id, store.userId())
        assertEquals(null, store.refreshToken())
    }

    @Test
    fun explicitServerRefusalDoesNotUseTheCachedPassword() = runTest {
        val store = MemTokenStore()
        val previousSession = SessionManager(FakeAuthApi(), store)
        previousSession.login(USER.email, "known-password")
        previousSession.logout()

        for (code in listOf(401, 403, 429)) {
            val session = SessionManager(FakeAuthApi(loginHttpStatus = code), store)
            val failure = runCatching { session.login(USER.email, "known-password") }.exceptionOrNull()
            assertEquals(code, (failure as? HttpException)?.code())
            assertEquals(null, store.userId())
        }
    }

    @Test
    fun unavailableVaultAfterOnlineLoginStillAllowsLocalAccess() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(502))
            val cryptoApi = Retrofit.Builder()
                .baseUrl(server.url("/api/v1/"))
                .addConverterFactory(MoshiConverterFactory.create())
                .build()
                .create(CryptoApi::class.java)
            val store = MemTokenStore()
            val session = SessionManager(FakeAuthApi(), store, cryptoApi = cryptoApi)

            val (user, _) = session.loginWithVault(USER.email, "known-password")

            assertEquals(USER.id, user.id)
            assertEquals(USER.id, store.userId())
            assertEquals(null, store.refreshToken())
        }
    }

    @Test
    fun changedPassword_replacesOfflinePassword() = runTest {
        val store = MemTokenStore()
        val onlineSession = SessionManager(FakeAuthApi(), store)
        onlineSession.login("a@b.c", "old-password")
        onlineSession.changePassword("old-password", "new-password")
        onlineSession.logout()

        val offlineSession = SessionManager(FakeAuthApi(failLoginOffline = true), store)
        assertTrue(runCatching {
            offlineSession.login("a@b.c", "old-password")
        }.exceptionOrNull() is IOException)
        assertEquals("u1", offlineSession.login("a@b.c", "new-password").id)
    }
}
