package com.florapin.app.capture

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Réglages locaux des fonctionnalités expérimentales (par appareil).
 *
 * L'amélioration photo locale hors ligne (`FENet Nano V9.1`) est désactivée
 * par défaut tant qu'elle est en phase expérimentale.
 */
class ExperimentalFeaturesPreferences(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isPhotoEnhancementEnabled(): Boolean =
        prefs.getBoolean(KEY_PHOTO_ENHANCEMENT, DEFAULT_PHOTO_ENHANCEMENT)

    fun setPhotoEnhancementEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_PHOTO_ENHANCEMENT, enabled) }
    }

    /** Flux réactif émettant la valeur courante puis chaque modification de la préférence. */
    fun photoEnhancementFlow(): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KEY_PHOTO_ENHANCEMENT) {
                trySend(isPhotoEnhancementEnabled())
            }
        }
        trySend(isPhotoEnhancementEnabled())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    companion object {
        internal const val PREFS_NAME = "florapin_experimental"
        private const val KEY_PHOTO_ENHANCEMENT = "photo_enhancement_enabled"
        private const val DEFAULT_PHOTO_ENHANCEMENT = false
    }
}
