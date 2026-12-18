package com.florapin.app

import android.app.Application
import androidx.work.Configuration
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.annotation.ExperimentalCoilApi
import coil.disk.DiskCache
import coil.imageLoader
import com.florapin.app.capture.removeLegacyPhotoModels
import com.florapin.app.crypto.E2eeMediaInterceptor
import com.florapin.app.data.AccountStorage
import com.florapin.app.data.FloraDatabase
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.onboarding.OnboardingPrefs
import com.florapin.app.sync.ConnectivityObserver
import com.florapin.app.sync.SyncPreferences
import com.florapin.app.sync.SyncScheduler
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Classe Application : porte le cycle de vie app-scoped de l'observation réseau
 * et amorce la synchronisation (NODE-50).
 *
 * Implémente [ImageLoaderFactory] pour déchiffrer à la volée les médias E2EE
 * (`FPE1`) via [E2eeMediaInterceptor] sans jamais transmettre d'en-tête
 * `Authorization` aux URLs présignées MinIO.
 */
class FlorapinApp : Application(), Configuration.Provider, ImageLoaderFactory {

    private lateinit var connectivityObserver: ConnectivityObserver
    private val photoCaches = mutableMapOf<File, DiskCache>()

    // Initialisation à la demande : SyncScheduler utilise toujours
    // WorkManager.getInstance(context), qui consultera cette configuration au
    // premier travail planifié.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(): ImageLoader {
        val directory = AccountStorage.current(this).imageCacheDir(this)
        return ImageLoader.Builder(this)
            .diskCache {
                synchronized(photoCaches) {
                    photoCaches.getOrPut(directory) { DiskCache.Builder().directory(directory).build() }
                }
            }
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor(E2eeMediaInterceptor())
                    .build()
            }
            .build()
    }

    @OptIn(ExperimentalCoilApi::class)
    internal fun useCurrentAccountImageCache() {
        val previous = imageLoader
        if (previous.diskCache?.directory?.toFile() != AccountStorage.current(this).imageCacheDir(this)) {
            replaceImageLoader(previous)
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    internal fun releaseImageCache(storage: AccountStorage) {
        val directory = storage.imageCacheDir(this)
        val previous = imageLoader
        if (previous.diskCache?.directory?.toFile() == directory) replaceImageLoader(previous)
        synchronized(photoCaches) { photoCaches.remove(directory) }?.clear()
    }

    private fun replaceImageLoader(previous: ImageLoader) {
        previous.shutdown()
        Coil.setImageLoader(newImageLoader())
    }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch { removeLegacyPhotoModels(noBackupFilesDir) }

        // Relance la sync à chaque retour réseau (le worker est no-op si non connecté).
        connectivityObserver = ConnectivityObserver(this)
        connectivityObserver.start { SyncScheduler.syncNow(this) }

        val hasSession = EncryptedTokenStore(this).refreshToken() != null

        // Passage du défaut de sync ON → OFF : fige l'état des installations
        // existantes (session présente) pour qu'une mise à jour ne coupe pas leur
        // sync. Sans effet sur les nouvelles installations (nouveau défaut OFF).
        SyncPreferences(this).migrateDefaultForExistingInstall(hasSession)

        // Introduction de l'onboarding : une mise à jour ne doit pas le ré-afficher
        // à une installation existante. On la détecte à moindre coût (sans requête
        // Room sur le thread principal) : session active ou base locale déjà créée
        // (le fichier n'existe qu'après une première utilisation de l'app).
        val hasExistingData = hasSession || getDatabasePath(FloraDatabase.DB_NAME).exists()
        OnboardingPrefs(this).markSeenForExistingInstall(hasExistingData)

        // Si déjà connecté au démarrage : planifie la sync périodique et une passe
        // immédiate.
        if (hasSession) {
            SyncScheduler.schedulePeriodic(this)
            SyncScheduler.syncNow(this)
        }
    }
}
