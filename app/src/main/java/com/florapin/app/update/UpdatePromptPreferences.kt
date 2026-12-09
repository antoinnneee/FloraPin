package com.florapin.app.update

import android.content.Context

/** Mémorise la version que l'utilisateur a choisi de ne plus afficher. */
class UpdatePromptPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    fun dismissedVersionCode(): Int =
        preferences.getInt(KEY_DISMISSED_VERSION, NO_VERSION)

    fun shouldShow(availableVersionCode: Int): Boolean =
        dismissedVersionCode() != availableVersionCode

    fun dismiss(availableVersionCode: Int) {
        preferences.edit().putInt(KEY_DISMISSED_VERSION, availableVersionCode).apply()
    }

    companion object {
        const val NO_VERSION = -1
        private const val PREFS_NAME = "florapin_updates"
        private const val KEY_DISMISSED_VERSION = "dismissed_version_code"
    }
}
