package com.florapin.app.detail

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.FlowerRepository
import com.florapin.app.species.LocalSpecies
import com.florapin.app.species.LocalSpeciesCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** État de l'écran fiche Espèce (100 % local, catalogue TAXREF v18). */
data class SpeciesDetailUiState(
    val loading: Boolean = true,
    val species: LocalSpecies? = null,
    val flowers: List<FlowerEntity> = emptyList(),
    val error: String? = null,
)

/**
 * Fiche d'une espèce : résout l'espèce depuis le catalogue local embarqué et
 * observe localement « mes fleurs de cette espèce » (par species_id ou nom).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SpeciesDetailViewModel(
    application: Application,
    private val speciesId: String,
    private val loadCatalog: () -> LocalSpeciesCatalog,
) : AndroidViewModel(application) {

    private val repository = FlowerRepository.from(application)
    private val species = MutableStateFlow<LocalSpecies?>(null)
    private val error = MutableStateFlow<String?>(null)

    val state: StateFlow<SpeciesDetailUiState> = species
        .flatMapLatest { sp ->
            repository.observeBySpecies(speciesId, sp?.scientificName ?: speciesId)
                .combine(error) { flowers, err ->
                    SpeciesDetailUiState(
                        loading = sp == null && err == null,
                        species = sp,
                        flowers = flowers,
                        error = err,
                    )
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SpeciesDetailUiState(),
        )

    init {
        load()
    }

    fun load() {
        error.value = null
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching { loadCatalog().findByName(speciesId) }.getOrNull()
            }
            if (found != null) {
                species.value = found
            } else {
                error.value = "Espèce introuvable dans le catalogue local."
            }
        }
    }

    companion object {
        fun factory(context: Context, speciesId: String): ViewModelProvider.Factory {
            val app = context.applicationContext as Application
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(
                    modelClass: Class<T>,
                ): T = SpeciesDetailViewModel(app, speciesId) {
                    LocalSpeciesCatalog.loadFromProvider {
                        app.assets.open(LocalSpeciesCatalog.ASSET_FILE_NAME)
                    }
                } as T
            }
        }
    }
}
