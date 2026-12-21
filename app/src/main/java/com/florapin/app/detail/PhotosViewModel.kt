package com.florapin.app.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoEntity
import com.florapin.app.data.PhotoRepository
import com.florapin.app.sync.SyncScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Instantané permettant d'annuler la suppression unitaire d'une photo depuis la
 * visionneuse (y compris la promotion automatique d'une nouvelle couverture).
 */
data class DeletedPhotoSnapshot(
    val wasCover: Boolean,
    val previousFlower: FlowerEntity?,
    val photo: PhotoEntity,
    val wasHardDeleted: Boolean,
)

/**
 * Photos additionnelles d'une fleur (NODE-108) : observation, ajout, suppression
 * (unitaire ou avec promotion de la couverture suivante) et choix de la couverture.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotosViewModel(application: Application) : AndroidViewModel(application) {

    private val photoRepo = PhotoRepository.from(application)
    private val flowerRepo = FlowerRepository.from(application)
    private val flowerId = MutableStateFlow<Long?>(null)

    val photos: StateFlow<List<PhotoEntity>> = flowerId
        .filterNotNull()
        .flatMapLatest { id -> photoRepo.photosOf(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setFlowerId(id: Long) {
        if (flowerId.value != id) flowerId.value = id
    }

    fun addPhoto(imagePath: String) {
        val id = flowerId.value ?: return
        viewModelScope.launch {
            photoRepo.addLocalPhoto(id, imagePath)
            // Tente une sync immédiate : no-op si la synchronisation cloud est
            // désactivée (la photo reste alors uniquement sur l'appareil).
            SyncScheduler.syncNow(getApplication())
        }
    }

    fun deletePhoto(photo: PhotoEntity) {
        viewModelScope.launch { photoRepo.delete(photo) }
    }

    /**
     * Supprime une seule photo du groupe par son index dans la visionneuse
     * (0 = couverture, 1..N = photos additionnelles). Si la couverture est
     * supprimée alors qu'il reste d'autres photos, la suivante devient
     * automatiquement la nouvelle couverture. Sans effet s'il ne reste qu'une
     * seule photo.
     */
    fun deletePhotoAt(index: Int, onDeleted: (DeletedPhotoSnapshot) -> Unit = {}) {
        val id = flowerId.value ?: return
        val currentPhotos = photos.value
        if (currentPhotos.isEmpty()) return
        viewModelScope.launch {
            if (index == 0) {
                val flower = flowerRepo.getById(id) ?: return@launch
                val next = currentPhotos.firstOrNull() ?: return@launch
                val snapshot = DeletedPhotoSnapshot(
                    wasCover = true,
                    previousFlower = flower,
                    photo = next,
                    wasHardDeleted = next.serverId == null,
                )
                val promoted = if (next.imagePath.isNotEmpty()) {
                    flower.copy(
                        imagePath = next.imagePath,
                        remoteImageUrl = null,
                        remoteThumbnailUrl = null,
                        updatedAt = System.currentTimeMillis(),
                    )
                } else {
                    flower.copy(
                        imagePath = "",
                        remoteImageUrl = next.remoteUrl,
                        remoteThumbnailUrl = next.remoteThumbnailUrl,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                flowerRepo.update(promoted)
                photoRepo.delete(next)
                onDeleted(snapshot)
            } else {
                val target = currentPhotos.getOrNull(index - 1) ?: return@launch
                val snapshot = DeletedPhotoSnapshot(
                    wasCover = false,
                    previousFlower = null,
                    photo = target,
                    wasHardDeleted = target.serverId == null,
                )
                photoRepo.delete(target)
                onDeleted(snapshot)
            }
        }
    }

    /** Annule une suppression unitaire effectuée via [deletePhotoAt]. */
    fun restoreDeleted(snapshot: DeletedPhotoSnapshot) {
        viewModelScope.launch {
            if (snapshot.wasCover && snapshot.previousFlower != null) {
                flowerRepo.update(snapshot.previousFlower)
            }
            if (snapshot.wasHardDeleted) {
                photoRepo.insert(snapshot.photo.copy(id = 0))
            } else {
                photoRepo.update(snapshot.photo.copy(deletedAt = null))
            }
        }
    }

    /**
     * Définit une photo (locale) comme couverture : échange son fichier avec
     * l'image principale de la fleur. Sans effet pour une photo distante (sans
     * fichier local). Échange purement local (la couverture serveur est inchangée).
     */
    fun makeCover(photo: PhotoEntity) {
        val id = flowerId.value ?: return
        if (photo.imagePath.isEmpty()) return
        viewModelScope.launch {
            val flower = flowerRepo.getById(id) ?: return@launch
            val oldCover = flower.imagePath
            flowerRepo.update(flower.copy(imagePath = photo.imagePath))
            photoRepo.update(photo.copy(imagePath = oldCover, remoteUrl = null))
        }
    }

    /** Définit la photo d'index [index] (> 0) comme nouvelle couverture. */
    fun makeCoverAt(index: Int): Boolean {
        if (index <= 0) return false
        val target = photos.value.getOrNull(index - 1) ?: return false
        if (target.imagePath.isEmpty()) return false
        makeCover(target)
        return true
    }
}
