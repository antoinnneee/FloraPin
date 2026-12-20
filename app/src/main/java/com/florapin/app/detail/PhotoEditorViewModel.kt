package com.florapin.app.detail

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.florapin.app.capture.FENetModel
import com.florapin.app.capture.FENetPreview
import com.florapin.app.capture.PhotoSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Position relative indépendante des dimensions de la fenêtre et du fichier de rendu. */
internal class ComparisonPosition {
    var divider by mutableFloatStateOf(.5f)
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
}

/** Ne détient ni activité ni vue. La destination de navigation possède la session. */
internal class PhotoEditorViewModel(private val editor: GalleryPhotoEnhancement) : ViewModel() {
    var target by mutableStateOf<EditablePhoto?>(null)
        private set
    var viewerStart by mutableStateOf<Int?>(null)
    var session by mutableStateOf<Session?>(null)
        private set
    private var running: Job? = null

    class Session(val model: FENetModel) {
        val settings = MutableStateFlow(PhotoSettings())
        val position = ComparisonPosition()
        val previewPosition = ComparisonPosition()
        var comparison by mutableStateOf<PhotoComparison?>(null)
        var preview by mutableStateOf<FENetPreview?>(null)
        var rendering by mutableStateOf<Int?>(null)
        var saving by mutableStateOf(false)
        var failed by mutableStateOf(false)
        var confirmation by mutableStateOf<CompletableDeferred<Boolean>?>(null)

        fun apply() {
            if (saving || failed || comparison?.settings != settings.value || settings.value.intensity == 0) return
            if (confirmation?.complete(true) == true) saving = true
        }
    }

    fun open(photo: EditablePhoto) {
        if (target != null) return
        target = photo
        select(FENetModel.NANO)
    }

    fun dismiss() {
        if (session?.saving == true) return
        reset()
        target = null
    }

    fun reset() {
        if (session?.saving == true) return
        running?.cancel()
        running = null
        session = null
    }

    fun select(model: FENetModel) {
        val photo = target ?: return
        if (session != null) return
        val current = Session(model)
        session = current
        running = viewModelScope.launch {
            try {
                editor.edit(
                    photo, model,
                    onRender = { current.rendering = it },
                    onPreview = { current.preview = it },
                    settings = current.settings,
                ) { prepared ->
                    withContext(Dispatchers.Main.immediate) {
                        val decision = CompletableDeferred<Boolean>()
                        current.preview = null
                        current.comparison = prepared
                        current.confirmation = decision
                        try {
                            decision.await()
                        } finally {
                            current.confirmation = null
                        }
                    }
                }
                if (session === current) {
                    session = null
                    target = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (error !is Exception && error !is LinkageError && error !is OutOfMemoryError) throw error
                current.failed = true
                current.saving = false
                current.comparison = null
                current.preview = null
                Log.w("PhotoEnhancement", "Édition indisponible", error)
            }
        }
    }
}
