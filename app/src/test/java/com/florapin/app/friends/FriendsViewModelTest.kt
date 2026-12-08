package com.florapin.app.friends

import com.florapin.app.network.api.FriendshipsApi
import com.florapin.app.network.dto.AddFriendByIdRequest
import com.florapin.app.network.dto.CreateFriendshipRequest
import com.florapin.app.network.dto.FriendProfileDto
import com.florapin.app.network.dto.FriendUserDto
import com.florapin.app.network.dto.FriendshipDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.Response

private fun friendship(
    id: String,
    status: String,
    direction: String,
) = FriendshipDto(
    id = id,
    status = status,
    direction = direction,
    user = FriendUserDto("u-$id", "Nom $id", "$id@b.c"),
    createdAt = "2026-06-21T09:00:00Z",
)

private class FakeFriendshipsApi(
    var data: MutableList<FriendshipDto> = mutableListOf(),
    var profiles: Map<String, FriendProfileDto> = emptyMap(),
) : FriendshipsApi {
    var requested: String? = null
    var requestedById: String? = null
    var accepted: String? = null
    var removed: String? = null
    val requestedProfiles = mutableListOf<String>()

    override suspend fun list(): List<FriendshipDto> = data
    override suspend fun request(body: CreateFriendshipRequest): FriendshipDto {
        requested = body.email
        return friendship("new", "pending", "outgoing")
    }
    override suspend fun requestById(body: AddFriendByIdRequest): FriendshipDto {
        requestedById = body.userId
        return friendship("new", "pending", "outgoing")
    }
    override suspend fun accept(id: String): FriendshipDto {
        accepted = id
        return friendship(id, "accepted", "incoming")
    }
    override suspend fun profile(id: String): FriendProfileDto {
        requestedProfiles += id
        return profiles[id] ?: throw UnsupportedOperationException()
    }
    override suspend fun remove(id: String): Response<Unit> {
        removed = id
        return Response.success(null)
    }
    override suspend fun listBlocked(): List<com.florapin.app.network.dto.BlockedUserDto> = emptyList()
    override suspend fun block(userId: String): Response<Unit> = Response.success(Unit)
    override suspend fun unblock(userId: String): Response<Unit> = Response.success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class FriendsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun categorize_splitsByStatusAndDirection() {
        val state = FriendsViewModel.categorize(
            listOf(
                friendship("1", "pending", "incoming"),
                friendship("2", "pending", "outgoing"),
                friendship("3", "accepted", "incoming"),
            ),
        )
        assertEquals(listOf("1"), state.incoming.map { it.id })
        assertEquals(listOf("2"), state.outgoing.map { it.id })
        assertEquals(listOf("3"), state.friends.map { it.id })
    }

    @Test
    fun init_loadsAndCategorizes() = runTest {
        val api = FakeFriendshipsApi(
            mutableListOf(friendship("3", "accepted", "outgoing")),
        )
        val vm = FriendsViewModel(api)
        advanceUntilIdle()

        assertEquals(1, vm.state.value.friends.size)
        assertEquals(false, vm.state.value.loading)
    }

    @Test
    fun init_recoversExistingAvatarFromPublicProfile() = runTest {
        val relation = friendship("3", "accepted", "outgoing")
        val avatarUrl = "https://avatars.test/existing.webp"
        val api = FakeFriendshipsApi(
            data = mutableListOf(relation),
            profiles = mapOf(
                relation.user.id to FriendProfileDto(
                    id = relation.user.id,
                    displayName = relation.user.displayName,
                    avatarUrl = avatarUrl,
                    memberSince = "2025-01-01T00:00:00Z",
                    friendsSince = "2026-01-01T00:00:00Z",
                ),
            ),
        )

        val vm = FriendsViewModel(api)
        advanceUntilIdle()

        assertEquals(avatarUrl, vm.state.value.friends.single().user.avatarUrl)
        assertEquals(listOf(relation.user.id), api.requestedProfiles)
    }

    @Test
    fun invite_sendsRequestWithEmail() = runTest {
        val api = FakeFriendshipsApi()
        val vm = FriendsViewModel(api)
        advanceUntilIdle()

        vm.invite("  ami@florapin.fr  ")
        advanceUntilIdle()

        assertEquals("ami@florapin.fr", api.requested)
    }

    @Test
    fun addByScan_validCode_sendsRequestById() = runTest {
        val api = FakeFriendshipsApi()
        val vm = FriendsViewModel(api, selfUserId = "11111111-1111-1111-1111-111111111111")
        advanceUntilIdle()

        val other = "22222222-2222-2222-2222-222222222222"
        vm.addByScan(FriendQrCodec.encode(other))
        advanceUntilIdle()

        assertEquals(other, api.requestedById)
    }

    @Test
    fun addByScan_unknownPayload_setsErrorAndSkipsNetwork() = runTest {
        val api = FakeFriendshipsApi()
        val vm = FriendsViewModel(api)
        advanceUntilIdle()

        vm.addByScan("https://example.com/whatever")
        advanceUntilIdle()

        assertEquals(null, api.requestedById)
        assertEquals("QR code non reconnu.", vm.state.value.error)
    }

    @Test
    fun addByScan_ownCode_setsErrorAndSkipsNetwork() = runTest {
        val self = "33333333-3333-3333-3333-333333333333"
        val api = FakeFriendshipsApi()
        val vm = FriendsViewModel(api, selfUserId = self)
        advanceUntilIdle()

        vm.addByScan(FriendQrCodec.encode(self))
        advanceUntilIdle()

        assertEquals(null, api.requestedById)
    }

    @Test
    fun accept_callsApiAndRefreshes() = runTest {
        val api = FakeFriendshipsApi()
        val vm = FriendsViewModel(api)
        advanceUntilIdle()

        vm.accept("f1")
        advanceUntilIdle()

        assertEquals("f1", api.accepted)
    }
}
