package com.florapin.app.profile

import com.florapin.app.network.api.AuthApi
import com.florapin.app.network.auth.SessionDataCleaner
import com.florapin.app.network.auth.SessionManager
import com.florapin.app.network.auth.TokenStore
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

private val USER = UserDto("u1", "alice@flora.pin", "Alice", "2026-06-21T09:00:00Z")

private class MemTokenStore(displayName: String? = null) : TokenStore {
    private var a: String? = null
    private var r: String? = null
    private var name: String? = displayName
    private var accountId: String? = USER.id
    var cleared = false
        private set
    override fun accessToken() = a
    override fun refreshToken() = r
    override fun userId() = accountId
    override fun saveUserId(userId: String) { accountId = userId }
    override fun displayName() = name
    override fun saveDisplayName(displayName: String) { name = displayName }
    override fun save(accessToken: String, refreshToken: String) { a = accessToken; r = refreshToken }
    override fun clear() { a = null; r = null; name = null; accountId = null; cleared = true }
}

private class FakeAuthApi(
    private val failMe: Boolean = false,
    private val deleteStatus: Int = 204,
    private val changePasswordStatus: Int = 200,
) : AuthApi {
    var currentUser = USER
    var deletionRequests = 0
        private set

    override suspend fun register(body: RegisterRequest): AuthResponse = AuthResponse(USER, "acc", "ref")
    override suspend fun login(body: LoginRequest): AuthResponse = AuthResponse(USER, "acc", "ref")
    override suspend fun refresh(body: RefreshRequest): TokenPair = TokenPair("a", "r")
    override suspend fun logout(body: RefreshRequest): Response<Unit> = Response.success(null)
    override suspend fun me(): UserDto {
        if (failMe) throw RuntimeException("offline")
        return currentUser
    }
    override suspend fun deleteAccount(body: DeleteAccountRequest): Response<Unit> {
        deletionRequests++
        return if (deleteStatus in 200..299) Response.success(null)
        else Response.error("".toResponseBody(), okhttp3.Response.Builder()
            .code(deleteStatus)
            .message("err")
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .request(okhttp3.Request.Builder().url("http://localhost/users/me").build())
            .build())
    }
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
    ): TokenPair {
        if (changePasswordStatus !in 200..299) {
            throw retrofit2.HttpException(
                Response.error<Unit>("".toResponseBody(), okhttp3.Response.Builder()
                    .code(changePasswordStatus)
                    .message("err")
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .request(okhttp3.Request.Builder().url("http://localhost/auth/change-password").build())
                    .build()),
            )
        }
        return TokenPair("new-access", "new-refresh")
    }
}

/** Stats fixes ; le reste de l'API n'est pas sollicité par le profil. */
private class FakeIdentificationApi(
    private val accepted: Int = 3,
) : com.florapin.app.network.api.IdentificationApi {
    override suspend fun request(flowerId: String) = Response.success<Unit>(null)
    override suspend fun remind(flowerId: String) = Response.success<Unit>(null)
    override suspend fun cancel(flowerId: String) = Response.success<Unit>(null)
    override suspend fun listToIdentify() = emptyList<com.florapin.app.network.dto.FlowerDto>()
    override suspend fun listMyRequests() =
        emptyList<com.florapin.app.network.dto.MyIdentificationRequestDto>()
    override suspend fun propose(
        flowerId: String,
        body: com.florapin.app.network.dto.ProposeSpeciesRequest,
    ) = throw NotImplementedError()
    override suspend fun listProposals(flowerId: String) =
        emptyList<com.florapin.app.network.dto.SpeciesProposalDto>()
    override suspend fun acceptProposal(flowerId: String, proposalId: String, body: com.florapin.app.network.dto.AcceptProposalRequest) =
        throw NotImplementedError()
    override suspend fun thankProposal(flowerId: String, proposalId: String) =
        throw NotImplementedError()
    override suspend fun rejectProposal(flowerId: String, proposalId: String) =
        Response.success<Unit>(null)
    override suspend fun proposalStats() =
        com.florapin.app.network.dto.ProposalStatsDto(accepted)
}

/** Passerelle « collection » factice : badges + dernières fleurs fixes. */
private class FakeProfileCollection(
    private val badges: Int = 4,
    private val recent: List<RecentFlower> = listOf(
        RecentFlower(id = 1, thumbnailModel = "img-1", label = "Coquelicot"),
        RecentFlower(id = 2, thumbnailModel = "img-2", label = null),
    ),
) : ProfileCollection {
    override suspend fun badgeCount(): Int = badges
    override suspend fun recentFlowers(limit: Int): List<RecentFlower> = recent.take(limit)
}

private class FakeProfileDiagnostics(
    private val failure: Throwable? = null,
) : ProfileDiagnostics {
    var sends = 0
        private set
    var lastMessage: String? = null
        private set

    override suspend fun send(message: String?) {
        sends++
        lastMessage = message
        failure?.let { throw it }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun initialState_showsPersistedDisplayName() = runTest {
        val vm = ProfileViewModel(MemTokenStore(displayName = "Alice"), SessionManager(FakeAuthApi(), MemTokenStore()), FakeIdentificationApi())

        // Avant l'exécution de la coroutine de refresh : nom persisté, pas d'email.
        assertEquals("Alice", vm.state.value.displayName)
        assertEquals("", vm.state.value.email)
    }

    @Test
    fun refresh_fillsEmailFromNetwork() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(store, SessionManager(FakeAuthApi(), store), FakeIdentificationApi())

        advanceUntilIdle()

        assertEquals("Alice", vm.state.value.displayName)
        assertEquals("alice@flora.pin", vm.state.value.email)
        assertEquals(false, vm.state.value.loading)
        assertEquals(null, vm.state.value.error)
    }

    @Test
    fun loadStats_fillsAcceptedProposals() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(
            store,
            SessionManager(FakeAuthApi(), store),
            FakeIdentificationApi(accepted = 5),
        )

        advanceUntilIdle()

        assertEquals(5, vm.state.value.acceptedProposals)
    }

    @Test
    fun loadCollection_fillsBadgeCountAndRecentFlowers() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(
            store,
            SessionManager(FakeAuthApi(), store),
            FakeIdentificationApi(),
            collection = FakeProfileCollection(),
        )

        advanceUntilIdle()

        assertEquals(4, vm.state.value.badgeCount)
        assertEquals(2, vm.state.value.recentFlowers.size)
        assertEquals(1L, vm.state.value.recentFlowers.first().id)
    }

    @Test
    fun loadCollection_default_noopKeepsEmptyPreview() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(store, SessionManager(FakeAuthApi(), store), FakeIdentificationApi())

        advanceUntilIdle()

        // NOOP par défaut : 0 badge, aucun aperçu de fleur.
        assertEquals(0, vm.state.value.badgeCount)
        assertTrue(vm.state.value.recentFlowers.isEmpty())
    }

    @Test
    fun refresh_failure_keepsPersistedNameAndSetsError() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(store, SessionManager(FakeAuthApi(failMe = true), store), FakeIdentificationApi())

        advanceUntilIdle()

        assertEquals("Alice", vm.state.value.displayName)
        assertEquals("", vm.state.value.email)
        assertEquals("Impossible de rafraîchir le profil.", vm.state.value.error)
    }

    @Test
    fun deleteAccount_success_clearsSessionAndCallsOnDeleted() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        var purgedAccount: String? = null
        val session = SessionManager(FakeAuthApi(), store, SessionDataCleaner { purgedAccount = it })
        val vm = ProfileViewModel(store, session, FakeIdentificationApi())
        advanceUntilIdle()

        var deleted = false
        vm.deleteAccount("pw") { deleted = true }
        advanceUntilIdle()

        assertTrue(deleted)
        assertTrue(store.cleared)
        assertEquals(USER.id, purgedAccount)
        assertEquals(null, vm.state.value.deleteError)
    }

    @Test
    fun deleteAccount_ignoresAnOpenProfileAfterAccountSwitch() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val api = FakeAuthApi()
        var purgedAccount: String? = null
        val vm = ProfileViewModel(store, SessionManager(api, store, SessionDataCleaner { purgedAccount = it }), FakeIdentificationApi())
        advanceUntilIdle()

        store.saveUserId("u2")
        vm.deleteAccount("pw") { error("Aucun compte ne doit être supprimé.") }
        advanceUntilIdle()

        assertEquals(0, api.deletionRequests)
        assertEquals(null, purgedAccount)
        assertEquals("u2", store.userId())
        assertFalse(store.cleared)
        assertEquals("La session a changé. Reconnectez-vous au compte à supprimer.", vm.state.value.deleteError)
    }

    @Test
    fun deleteAccount_requiresTheServerToConfirmTheDisplayedAccount() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val api = FakeAuthApi()
        val session = SessionManager(api, store, SessionDataCleaner { error("La purge doit rester inactive.") })
        val vm = ProfileViewModel(store, session, FakeIdentificationApi())
        advanceUntilIdle()

        api.currentUser = USER.copy(id = "u2")
        vm.deleteAccount("pw") { error("Aucun compte ne doit être supprimé.") }
        advanceUntilIdle()

        assertEquals(0, api.deletionRequests)
        assertEquals(USER.id, store.userId())
        assertFalse(store.cleared)
        assertEquals("La session a changé. Reconnectez-vous au compte à supprimer.", vm.state.value.deleteError)
    }

    @Test
    fun changePassword_success_persistsNewTokensAndCallsOnSuccess() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(store, SessionManager(FakeAuthApi(), store), FakeIdentificationApi())
        advanceUntilIdle()

        var succeeded = false
        vm.changePassword("old", "nouveauPass1") { succeeded = true }
        advanceUntilIdle()

        assertTrue(succeeded)
        // La paire réémise pour l'appareil courant est bien persistée.
        assertEquals("new-access", store.accessToken())
        assertEquals("new-refresh", store.refreshToken())
        assertEquals("Mot de passe modifié.", vm.state.value.passwordMessage)
        assertEquals(null, vm.state.value.passwordError)
        assertFalse(vm.state.value.passwordSaving)
    }

    @Test
    fun changePassword_wrongOldPassword_setsErrorAndDoesNotCallOnSuccess() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(
            store,
            SessionManager(FakeAuthApi(changePasswordStatus = 401), store),
            FakeIdentificationApi(),
        )
        advanceUntilIdle()

        var succeeded = false
        vm.changePassword("old", "nouveauPass1") { succeeded = true }
        advanceUntilIdle()

        assertFalse(succeeded)
        assertEquals("Mot de passe actuel incorrect.", vm.state.value.passwordError)
        assertFalse(vm.state.value.passwordSaving)
    }

    @Test
    fun deleteAccount_wrongPassword_setsErrorAndKeepsSession() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        var purgedAccount: String? = null
        val session = SessionManager(FakeAuthApi(deleteStatus = 401), store, SessionDataCleaner { purgedAccount = it })
        val vm = ProfileViewModel(store, session, FakeIdentificationApi())
        advanceUntilIdle()
        // Le refresh initial appelle clear() ? non : seul deleteAccount le fait.
        val clearedBefore = store.cleared

        var deleted = false
        vm.deleteAccount("pw") { deleted = true }
        advanceUntilIdle()

        assertFalse(deleted)
        assertEquals(null, purgedAccount)
        assertEquals(clearedBefore, store.cleared)
        assertEquals("Mot de passe incorrect.", vm.state.value.deleteError)
        assertFalse(vm.state.value.deleting)
    }

    @Test
    fun sendDiagnostics_successShowsConfirmation() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val diagnostics = FakeProfileDiagnostics()
        val vm = ProfileViewModel(
            store,
            SessionManager(FakeAuthApi(), store),
            FakeIdentificationApi(),
            diagnostics = diagnostics,
        )
        advanceUntilIdle()

        vm.sendDiagnostics("  La synchronisation reste bloquée.  ")
        advanceUntilIdle()

        assertEquals(1, diagnostics.sends)
        assertEquals("La synchronisation reste bloquée.", diagnostics.lastMessage)
        assertFalse(vm.state.value.diagnosticsSending)
        assertFalse(vm.state.value.diagnosticsFailed)
        assertEquals("Journaux envoyés. Merci !", vm.state.value.diagnosticsMessage)
    }

    @Test
    fun sendDiagnostics_failureShowsRetryMessage() = runTest {
        val store = MemTokenStore(displayName = "Alice")
        val vm = ProfileViewModel(
            store,
            SessionManager(FakeAuthApi(), store),
            FakeIdentificationApi(),
            diagnostics = FakeProfileDiagnostics(RuntimeException("offline")),
        )
        advanceUntilIdle()

        vm.sendDiagnostics("")
        advanceUntilIdle()

        assertFalse(vm.state.value.diagnosticsSending)
        assertTrue(vm.state.value.diagnosticsFailed)
        assertEquals(
            "Envoi impossible. Vérifiez votre connexion.",
            vm.state.value.diagnosticsMessage,
        )
    }
}
