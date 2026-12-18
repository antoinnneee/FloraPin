package com.florapin.app.map

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.backgroundColor
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionColor
import org.maplibre.android.style.layers.PropertyFactory.fillOutlineColor
import org.maplibre.android.style.layers.PropertyFactory.iconColor
import org.maplibre.android.style.layers.PropertyFactory.iconHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOpacity
import org.maplibre.android.style.layers.PropertyFactory.iconOptional
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textOpacity
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions

internal fun MapStyle.usesDarkPalette(context: Context): Boolean {
    val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    return isDark(night == Configuration.UI_MODE_NIGHT_YES)
}

/** Teinte seulement le fond vectoriel, avant l'ajout des fleurs et du GPS. */
internal fun Style.applyMapPalette(style: MapStyle, context: Context) {
    if (style.tiles != MapStyle.BRIGHT) return
    val dark = style.usesDarkPalette(context)
    // Appliquer les teintes dès la première image du fond.
    transition = TransitionOptions(0, 0)
    fun tone(day: String, dusk: String) = if (dark) dusk else day
    val ground = tone("#FAF7EF", "#1B2C27")
    val water = tone("#ADD4EB", "#24535D")
    val building = tone("#EDE8E0", "#35443E")
    for (layer in layers) {
        val id = layer.id.lowercase()
        when (layer) {
            is BackgroundLayer -> layer.setProperties(backgroundColor(ground))
            is FillLayer -> {
                val color = when (layer.sourceLayer) {
                    "water" -> water
                    "park" -> tone("#DCEBCF", "#193D30")
                    "landcover" -> tone("#CEE4C4", "#123929")
                    "building" -> building
                    else -> if (dark) "#24362E" else continue
                }
                layer.setProperties(fillColor(color), fillOutlineColor(color))
            }
            is FillExtrusionLayer -> layer.setProperties(fillExtrusionColor(building))
            is LineLayer -> {
                val color = when {
                    layer.sourceLayer == "waterway" -> water
                    layer.sourceLayer == "boundary" -> tone("#AEAEB1", "#70837C")
                    !dark -> continue
                    "casing" in id || "outline" in id -> "#1A2926"
                    "motorway" in id || "trunk" in id || "primary" in id || "major" in id -> "#BEA362"
                    else -> "#51615B"
                }
                layer.setProperties(lineColor(color))
            }
            is SymbolLayer -> if (dark) {
                val major = layer.sourceLayer == "place"
                // Les cartouches du fond clair sont opaques. Garder la référence
                // de la route seule, avec le même contraste que les noms de rues.
                val shield = "shield" in id
                if (shield) layer.setProperties(iconImage(""), iconOptional(true))
                layer.setProperties(
                    textColor(Color.WHITE),
                    textHaloWidth(if (layer.sourceLayer == "poi") 0f else 1f),
                    iconHaloWidth(0f),
                    textOpacity(if (major || shield) 1f else 0.84f),
                    textHaloColor(Color.BLACK),
                    iconColor(Color.WHITE),
                    iconOpacity(if (major || shield) 1f else 0.65f),
                )
            }
        }
    }
}
