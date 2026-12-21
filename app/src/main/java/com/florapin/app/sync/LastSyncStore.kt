package com.florapin.app.sync

import android.content.Context
import androidx.core.content.edit
import com.florapin.app.data.AccountStorage

/** Persiste l'horodatage serveur du dernier pull réussi (curseur de sync). */
interface LastSyncStore {
    fun get(): String?
    fun set(value: String)

    /** Réinitialise le curseur (force un full-pull au prochain login). */
    fun clear() {}
}

class PrefsLastSyncStore(context: Context) : LastSyncStore {
    private val prefs =
        context.applicationContext.getSharedPreferences(
            AccountStorage.current(context).name("florapin_sync"),
            Context.MODE_PRIVATE,
        )

    override fun get(): String? = prefs.getString(KEY, null)

    override fun set(value: String) {
        prefs.edit { putString(KEY, value) }
    }

    override fun clear() {
        prefs.edit { remove(KEY) }
    }

    private companion object {
        const val KEY = "last_sync_at"
    }
}
