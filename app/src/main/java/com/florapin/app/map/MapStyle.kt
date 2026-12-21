package com.florapin.app.map

import android.content.Context
import androidx.core.content.edit

/** Identifiants des préférences locales. Seul [tiles] désigne un fond MapTiler. */
enum class MapStyle(val id: String, val label: String) {
    AUTO("auto", "Automatique"),
    DARK("dark", "Sombre"),
    BRIGHT("bright-v2", "Clair"),
    SATELLITE("satellite", "Satellite"),
    HYBRID("hybrid", "Hybride"),
    WINTER("winter-v2", "Hiver"),
    ;

    // Les trois palettes utilisent les mêmes tuiles et les mêmes zones hors ligne.
    val tiles: MapStyle get() = if (this == AUTO || this == DARK) BRIGHT else this

    fun isDark(night: Boolean) = this == DARK || (this == AUTO && night)

    companion object {
        val DEFAULT = BRIGHT

        fun fromId(id: String?): MapStyle = entries.find { it.id == id } ?: DEFAULT
    }
}

/** Construit l'URL de style MapTiler pour un style donné. */
fun mapTilerStyleUrl(apiKey: String, style: MapStyle): String =
    "https://api.maptiler.com/maps/${style.tiles.id}/style.json?key=$apiKey"

/**
 * Préférence locale du style de carte choisi (réglage par appareil). Partagée
 * entre la carte principale et la mini-carte du détail.
 */
class MapStylePreferences(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("florapin_map", Context.MODE_PRIVATE)

    fun get(): MapStyle = MapStyle.fromId(prefs.getString(KEY, MapStyle.AUTO.id))

    fun set(style: MapStyle) {
        prefs.edit { putString(KEY, style.id) }
    }

    private companion object {
        const val KEY = "map_style"
    }
}
