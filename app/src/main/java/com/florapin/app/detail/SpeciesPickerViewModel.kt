package com.florapin.app.detail

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.species.LocalSpeciesCatalog
import com.florapin.app.species.LocalSpeciesMatch
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Autocomplétion d'espèce 100 % locale (catalogue TAXREF v18 embarqué).
 * Instantanée, hors ligne, insensible à la casse/accents/tirets, et sans
 * aucune fuite de la saisie vers le serveur.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SpeciesPickerViewModel(
    private val searchDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onLoadError: (Throwable) -> Unit = {},
    private val loadCatalog: () -> LocalSpeciesCatalog,
) : ViewModel() {

    private val query = MutableStateFlow("")

    val suggestions: StateFlow<List<LocalSpeciesMatch>> = query
        .map { it.trim() }
        .debounce(80)
        .distinctUntilChanged()
        .flatMapLatest { term ->
            flow {
                if (term.length < LocalSpeciesCatalog.MIN_QUERY_LENGTH) {
                    emit(emptyList())
                } else {
                    emit(
                        runCatching { loadCatalog().searchMatches(term, SUGGESTION_LIMIT) }
                            .onFailure(onLoadError)
                            .getOrDefault(emptyList()),
                    )
                }
            }.flowOn(searchDispatcher)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /** Met à jour le terme recherché (déclenche la recherche locale). */
    fun onQueryChange(value: String) {
        query.value = value
    }

    /** Vide les suggestions (ex. après sélection). */
    fun clear() {
        query.value = ""
    }

    companion object {
        private const val TAG = "SpeciesPicker"
        private const val SUGGESTION_LIMIT = 8

        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SpeciesPickerViewModel(
                        onLoadError = { err ->
                            Log.w(TAG, "Échec du chargement ou de la recherche TAXREF", err)
                        },
                    ) {
                        LocalSpeciesCatalog.loadFromProvider {
                            appContext.assets.open(LocalSpeciesCatalog.ASSET_FILE_NAME)
                        }
                    } as T
            }
        }
    }
}
