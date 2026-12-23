package com.florapin.desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.KeyDistributionEngine
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.crypto.VaultOutcome
import com.florapin.app.network.auth.SessionManager
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.AcceptProposalRequest
import com.florapin.app.network.dto.AlbumDto
import com.florapin.app.network.dto.CreateAlbumRequest
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.MyIdentificationRequestDto
import com.florapin.app.network.dto.ProposeSpeciesRequest
import com.florapin.app.network.dto.SetAlbumCoverRequest
import com.florapin.app.species.LocalSpeciesCatalog
import com.florapin.app.species.LocalSpeciesMatch
import com.florapin.app.network.dto.UpdateAlbumRequest
import com.florapin.app.network.dto.UpdateFlowerRequest
import com.florapin.app.network.dto.UserDto
import com.florapin.app.network.dto.VaultDto
import com.florapin.desktop.core.CompanionApis
import com.florapin.desktop.core.DesktopNetwork
import com.florapin.desktop.core.FileTokenStore
import com.florapin.desktop.core.ImageStore
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import retrofit2.HttpException

enum class Section(val label: String) {
    LIBRARY("Photothèque"),
    ALBUMS("Albums"),
    MAP("Carte"),
    IDENTIFY("Identification"),
    SHARED("Partagées avec moi"),
    SETTINGS("Réglages"),
}

enum class SortOrder(val label: String) {
    DATE_DESC("Plus récentes"),
    DATE_ASC("Plus anciennes"),
    SPECIES("Espèce"),
}

class AppModel(private val scope: CoroutineScope) {

    val tokenStore = FileTokenStore()
    val preferences = Preferences()
    val selection = Selection()

    private var apis: CompanionApis = DesktopNetwork.create(tokenStore)
    private var session: SessionManager = DesktopNetwork.sessionManager(apis, tokenStore)

    // ── Session & coffre E2EE ──────────────────────────────────────────────
    var user by mutableStateOf<UserDto?>(null)
        private set
    var restoringSession by mutableStateOf(true)
        private set
    var signingIn by mutableStateOf(false)
        private set
    var signInError by mutableStateOf<String?>(null)

    var pendingRecoveryCodeToShow by mutableStateOf<String?>(null)
        private set
    var pendingRecoveryVault by mutableStateOf<VaultDto?>(null)
        private set
    var recoveryBusy by mutableStateOf(false)
        private set
    var recoveryError by mutableStateOf<String?>(null)

    private var pendingLoginUser: UserDto? = null
    private var pendingLoginEmail: String? = null
    private var pendingLoginPassword: String? = null

    // ── Données ────────────────────────────────────────────────────────────
    var myFlowers by mutableStateOf<List<FlowerDto>>(emptyList())
        private set
    var sharedFlowers by mutableStateOf<List<FlowerDto>>(emptyList())
        private set
    var albums by mutableStateOf<List<AlbumDto>>(emptyList())
        private set
    var toIdentify by mutableStateOf<List<FlowerDto>>(emptyList())
        private set
    var myIdentificationRequests by mutableStateOf<List<MyIdentificationRequestDto>>(emptyList())
        private set

    var loading by mutableStateOf(false)
        private set

    var status by mutableStateOf<String?>(null)

    private var currentSection by mutableStateOf(
        runCatching { Section.valueOf(preferences.lastSection) }.getOrDefault(Section.LIBRARY),
    )

    var section: Section
        get() = currentSection
        set(value) {
            currentSection = value
            preferences.lastSection = value.name
        }

    var query by mutableStateOf("")
    var sortOrder by mutableStateOf(SortOrder.DATE_DESC)
    var onlyUnidentified by mutableStateOf(false)
    var selectedAlbumId by mutableStateOf<String?>(null)
    var viewerFlowerId by mutableStateOf<String?>(null)

    val visibleFlowers: List<FlowerDto>
        get() {
            val base = when (section) {
                Section.SHARED -> sharedFlowers
                Section.ALBUMS -> selectedAlbum()?.let { album ->
                    album.flowers.ifEmpty { myFlowers.filter { it.id in album.flowerIds } }
                } ?: emptyList()
                Section.MAP -> myFlowers + sharedFlowers
                else -> myFlowers
            }
            return base.filter(::matchesFilters).sortedWith(comparator())
        }

    fun flowerById(id: String): FlowerDto? =
        myFlowers.firstOrNull { it.id == id }
            ?: sharedFlowers.firstOrNull { it.id == id }
            ?: toIdentify.firstOrNull { it.id == id }
            ?: albums.firstNotNullOfOrNull { album -> album.flowers.firstOrNull { it.id == id } }

    fun selectedAlbum(): AlbumDto? = albums.firstOrNull { it.id == selectedAlbumId }

    fun isMine(flower: FlowerDto): Boolean = flower.ownerId == user?.id

    private fun matchesFilters(flower: FlowerDto): Boolean {
        if (onlyUnidentified && !flower.needsIdentification) return false
        val q = query.trim()
        if (q.isEmpty()) return true
        return listOfNotNull(
            flower.species,
            flower.speciesRef?.commonName,
            flower.speciesRef?.scientificName,
            flower.notes,
            flower.ownerName,
        ).any { it.contains(q, ignoreCase = true) } ||
            flower.tags.any { it.contains(q, ignoreCase = true) }
    }

    private fun comparator(): Comparator<FlowerDto> = when (sortOrder) {
        SortOrder.DATE_DESC -> compareByDescending { it.takenAt }
        SortOrder.DATE_ASC -> compareBy { it.takenAt }
        SortOrder.SPECIES -> compareBy(
            { (it.speciesRef?.commonName ?: it.species ?: "").lowercase() },
            { it.takenAt },
        )
    }

    // ── Cycle de vie ───────────────────────────────────────────────────────

    fun restoreSession() {
        scope.launch {
            restoringSession = true
            if (tokenStore.refreshToken() != null) {
                runCatching { apis.auth.me() }
                    .onSuccess {
                        user = it
                        refreshAll()
                    }
                    .onFailure {
                        if (it is HttpException && it.code() in listOf(401, 403)) {
                            tokenStore.clear()
                            MediaKeyRegistry.clear()
                        }
                    }
            }
            restoringSession = false
        }
    }

    fun signIn(email: String, password: String) {
        scope.launch {
            signingIn = true
            signInError = null
            val trimmedEmail = email.trim()
            try {
                val (loggedUser, outcome) = session.loginWithVault(trimmedEmail, password)
                when (outcome) {
                    is VaultOutcome.Created -> {
                        pendingLoginUser = loggedUser
                        pendingLoginEmail = trimmedEmail
                        pendingRecoveryCodeToShow = outcome.recoveryCode
                    }
                    is VaultOutcome.NeedsRecoveryCode -> {
                        pendingLoginUser = loggedUser
                        pendingLoginEmail = trimmedEmail
                        pendingLoginPassword = password
                        pendingRecoveryVault = outcome.vault
                    }
                    is VaultOutcome.Unlocked, null -> {
                        tokenStore.saveLastEmail(trimmedEmail)
                        user = loggedUser
                        refreshAll()
                    }
                }
            } catch (e: Exception) {
                signInError = readableError(e, "Connexion impossible")
            } finally {
                signingIn = false
            }
        }
    }

    fun confirmRecoveryCodeShown() {
        val loggedUser = pendingLoginUser ?: return
        pendingLoginEmail?.let { tokenStore.saveLastEmail(it) }
        pendingLoginUser = null
        pendingLoginEmail = null
        pendingLoginPassword = null
        pendingRecoveryCodeToShow = null
        user = loggedUser
        refreshAll()
    }

    fun submitRecoveryCode(code: String) {
        val vault = pendingRecoveryVault ?: return
        val loggedUser = pendingLoginUser ?: return
        if (recoveryBusy) return
        scope.launch {
            recoveryBusy = true
            recoveryError = null
            try {
                session.recoverVault(vault, code, pendingLoginPassword)
                pendingRecoveryVault = null
                pendingLoginEmail?.let { tokenStore.saveLastEmail(it) }
                pendingLoginUser = null
                pendingLoginEmail = null
                pendingLoginPassword = null
                user = loggedUser
                refreshAll()
            } catch (_: Exception) {
                recoveryError = "Clé de récupération invalide."
            } finally {
                recoveryBusy = false
            }
        }
    }

    fun resetVaultForced() {
        val password = pendingLoginPassword ?: return
        if (recoveryBusy) return
        scope.launch {
            recoveryBusy = true
            recoveryError = null
            try {
                val created = session.resetVaultForced(password)
                pendingRecoveryVault = null
                pendingLoginPassword = null
                pendingRecoveryCodeToShow = created.recoveryCode
            } catch (e: Exception) {
                recoveryError = readableError(e, "Réinitialisation impossible")
            } finally {
                recoveryBusy = false
            }
        }
    }

    fun signOut() {
        scope.launch {
            runCatching { session.logout() }
            MediaKeyRegistry.clear()
            ImageStore.clearDiskCache()
            pendingRecoveryCodeToShow = null
            pendingRecoveryVault = null
            pendingLoginUser = null
            pendingLoginEmail = null
            pendingLoginPassword = null
            user = null
            myFlowers = emptyList()
            sharedFlowers = emptyList()
            albums = emptyList()
            toIdentify = emptyList()
            myIdentificationRequests = emptyList()
            selection.clear()
            section = Section.LIBRARY
        }
    }

    fun refreshAll() {
        scope.launch {
            loading = true
            runCatching { KeyDistributionEngine(apis.crypto, tokenStore).syncPendingGrants() }
            runCatching { decryptFlowers(apis.flowers.list()) }
                .onSuccess { myFlowers = it }
                .onFailure { status = readableError(it, "Photos non chargées") }
            runCatching { decryptFlowers(apis.shares.sharedWithMe()) }
                .onSuccess { sharedFlowers = it }
            runCatching { apis.albums.list().map(::decryptAlbum) }
                .onSuccess { albums = it }
            runCatching { decryptFlowers(apis.identification.listToIdentify()) }
                .onSuccess { toIdentify = it }
            runCatching { decryptMyRequests(apis.identification.listMyRequests()) }
                .onSuccess { myIdentificationRequests = it }
            selection.retain(
                (myFlowers + sharedFlowers).mapTo(mutableSetOf()) { it.id },
            )
            loading = false
        }
    }

    // ── Albums ─────────────────────────────────────────────────────────────

    fun createAlbum(name: String) = run("Album « $name » créé") {
        val album = decryptAlbum(
            apis.albums.create(
                CreateAlbumRequest(name = name.trim(), clientId = UUID.randomUUID().toString()),
            ),
        )
        albums = albums + album
        selectedAlbumId = album.id
    }

    fun renameAlbum(id: String, name: String) = run("Album renommé") {
        val updated = decryptAlbum(apis.albums.rename(id, UpdateAlbumRequest(name.trim())))
        albums = albums.map { if (it.id == id) updated else it }
    }

    fun deleteAlbum(id: String) = run("Album supprimé") {
        apis.albums.delete(id)
        albums = albums.filterNot { it.id == id }
        if (selectedAlbumId == id) selectedAlbumId = null
    }

    fun addToAlbum(albumId: String, flowerIds: Collection<String>) {
        val album = albums.firstOrNull { it.id == albumId } ?: return
        val toAdd = flowerIds.filterNot { it in album.flowerIds }
        if (toAdd.isEmpty()) {
            status = "Déjà dans « ${album.name} »"
            return
        }
        run("${toAdd.size} photo(s) ajoutée(s) à « ${album.name} »") {
            var latest = album
            toAdd.forEach { flowerId ->
                latest = decryptAlbum(
                    apis.albums.addFlower(
                        albumId,
                        com.florapin.app.network.dto.AddFlowerToAlbumRequest(flowerId),
                    ),
                )
            }
            runCatching { KeyDistributionEngine(apis.crypto, tokenStore).syncPendingGrants() }
            albums = albums.map { if (it.id == albumId) latest else it }
        }
    }

    fun removeFromAlbum(albumId: String, flowerIds: Collection<String>) =
        run("${flowerIds.size} photo(s) retirée(s) de l'album") {
            var latest: AlbumDto? = null
            flowerIds.forEach {
                latest = decryptAlbum(apis.albums.removeFlower(albumId, it))
            }
            latest?.let { updated -> albums = albums.map { if (it.id == albumId) updated else it } }
        }

    fun setAlbumCover(albumId: String, flowerId: String?) = run("Couverture mise à jour") {
        val updated = decryptAlbum(apis.albums.setCover(albumId, SetAlbumCoverRequest(flowerId)))
        albums = albums.map { if (it.id == albumId) updated else it }
    }

    // ── Fleurs ─────────────────────────────────────────────────────────────

    fun deleteFlowers(ids: Collection<String>) = run("${ids.size} photo(s) supprimée(s)") {
        ids.forEach { apis.flowers.delete(it) }
        myFlowers = myFlowers.filterNot { it.id in ids }
        selection.retain(myFlowers.mapTo(mutableSetOf()) { it.id })
    }

    fun updateFlower(
        id: String,
        notes: String? = null,
        species: String? = null,
        clearSpecies: Boolean = false,
    ) =
        run("Fiche mise à jour") {
            val existing = flowerById(id)
            val contentKey = MediaKeyRegistry.contentKeyForFlower(id)
            val req = if (existing?.encryptionVersion == 1 && contentKey != null) {
                UpdateFlowerRequest(
                    encryptionVersion = 1,
                    encryptedPayload = FlowerCryptoMapper.encryptMeta(
                        notes = notes ?: existing.notes,
                        species = if (clearSpecies) null else (species ?: existing.species),
                        tags = existing.tags,
                        contentKey = contentKey,
                    ),
                )
            } else {
                UpdateFlowerRequest(
                    notes = notes,
                    species = if (clearSpecies) "" else species,
                )
            }
            val updated = FlowerCryptoMapper.decryptFlower(
                apis.flowers.update(id, req),
                tokenStore.identityKeyPair(),
            )
            myFlowers = myFlowers.map { if (it.id == id) updated else it }
        }

    // ── Identification collaborative ───────────────────────────────────────

    fun requestIdentification(ids: Collection<String>) =
        run("Demande d'identification envoyée à vos amis") {
            ids.forEach { apis.identification.request(it) }
            myFlowers = decryptFlowers(apis.flowers.list())
            myIdentificationRequests = decryptMyRequests(apis.identification.listMyRequests())
        }

    fun cancelIdentification(flowerId: String) = run("Demande annulée") {
        apis.identification.cancel(flowerId)
        myFlowers = decryptFlowers(apis.flowers.list())
        myIdentificationRequests = decryptMyRequests(apis.identification.listMyRequests())
    }

    fun proposeSpecies(flowerId: String, species: String) = run("Proposition envoyée") {
        val trimmed = species.trim()
        val contentKey = MediaKeyRegistry.contentKeyForFlower(flowerId)
        val req = if (contentKey != null) {
            ProposeSpeciesRequest(
                species = null,
                encryptionVersion = 1,
                encryptedSpecies = FlowerCryptoMapper.encryptProposal(trimmed, contentKey),
            )
        } else {
            ProposeSpeciesRequest(species = trimmed)
        }
        apis.identification.propose(flowerId, req)
        toIdentify = decryptFlowers(apis.identification.listToIdentify())
    }

    fun acceptProposal(flowerId: String, proposalId: String) = run("Espèce appliquée") {
        val flower = flowerById(flowerId)
        val proposal = myIdentificationRequests
            .firstOrNull { it.flower.id == flowerId }
            ?.proposals
            ?.firstOrNull { it.id == proposalId }
        val contentKey = MediaKeyRegistry.contentKeyForFlower(flowerId)
        val req = if (flower?.encryptionVersion == 1 && contentKey != null && proposal != null) {
            AcceptProposalRequest(
                encryptedPayload = FlowerCryptoMapper.encryptMeta(
                    notes = flower.notes,
                    species = proposal.species,
                    tags = flower.tags,
                    contentKey = contentKey,
                ),
            )
        } else {
            AcceptProposalRequest()
        }
        apis.identification.acceptProposal(flowerId, proposalId, req)
        myFlowers = decryptFlowers(apis.flowers.list())
        myIdentificationRequests = decryptMyRequests(apis.identification.listMyRequests())
    }

    fun rejectProposal(flowerId: String, proposalId: String) = run("Proposition refusée") {
        apis.identification.rejectProposal(flowerId, proposalId)
        myIdentificationRequests = decryptMyRequests(apis.identification.listMyRequests())
    }

    fun thankProposal(flowerId: String, proposalId: String) = run("Merci envoyé 🌸") {
        apis.identification.thankProposal(flowerId, proposalId)
        myIdentificationRequests = decryptMyRequests(apis.identification.listMyRequests())
    }

    suspend fun searchSpecies(term: String): List<LocalSpeciesMatch> =
        if (term.trim().length < LocalSpeciesCatalog.MIN_QUERY_LENGTH) {
            emptyList()
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching {
                    LocalSpeciesCatalog.loadFromProvider {
                        AppModel::class.java.getResourceAsStream("/${LocalSpeciesCatalog.ASSET_FILE_NAME}")
                            ?: error("Ressource TAXREF introuvable : ${LocalSpeciesCatalog.ASSET_FILE_NAME}")
                    }.searchMatches(term.trim(), limit = 8)
                }.getOrDefault(emptyList())
            }
        }

    // ── Chiffrement E2EE helpers ───────────────────────────────────────────

    private fun decryptFlowers(list: List<FlowerDto>): List<FlowerDto> {
        val kp = tokenStore.identityKeyPair()
        return list.map { FlowerCryptoMapper.decryptFlower(it, kp) }
    }

    private fun decryptAlbum(album: AlbumDto): AlbumDto {
        val kp = tokenStore.identityKeyPair()
        return album.copy(
            flowers = album.flowers.map { FlowerCryptoMapper.decryptFlower(it, kp) },
        )
    }

    private fun decryptMyRequests(
        list: List<MyIdentificationRequestDto>,
    ): List<MyIdentificationRequestDto> {
        val kp = tokenStore.identityKeyPair()
        return list.map { req ->
            val decFlower = FlowerCryptoMapper.decryptFlower(req.flower, kp)
            req.copy(
                flower = decFlower,
                proposals = req.proposals.map { p -> FlowerCryptoMapper.decryptProposal(p) },
            )
        }
    }

    private fun run(successMessage: String, block: suspend () -> Unit) {
        scope.launch {
            loading = true
            try {
                block()
                status = successMessage
            } catch (e: Exception) {
                status = readableError(e, "Action impossible")
            } finally {
                loading = false
            }
        }
    }

    private fun readableError(error: Throwable, prefix: String): String = when {
        error is IOException -> "$prefix : serveur injoignable. Vérifiez votre connexion."
        error is HttpException && error.code() == 401 ->
            "$prefix : identifiants refusés."
        error is HttpException && error.code() == 403 ->
            "$prefix : action non autorisée."
        error is HttpException && error.code() == 404 ->
            "$prefix : élément introuvable (peut-être déjà supprimé)."
        error is HttpException && error.code() == 409 ->
            "$prefix : trop tôt, réessayez plus tard."
        error is HttpException -> "$prefix (erreur ${error.code()})."
        else -> "$prefix : ${error.message ?: "erreur inattendue"}"
    }
}
