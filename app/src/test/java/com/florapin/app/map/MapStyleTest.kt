package com.florapin.app.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MapStyleTest {

    @Test
    fun selectorOnlyExposesSupportedBaseStyles() {
        assertEquals(
            listOf("Automatique", "Sombre", "Clair", "Satellite", "Hybride", "Hiver"),
            MapStyle.entries.map { it.label },
        )
    }

    @Test
    fun palettesReuseOfflineTilesAndRespectExplicitChoices() {
        for (style in listOf(MapStyle.AUTO, MapStyle.DARK, MapStyle.BRIGHT)) {
            assertEquals(MapStyle.BRIGHT, style.tiles)
            assertEquals(mapTilerStyleUrl("test", MapStyle.BRIGHT), mapTilerStyleUrl("test", style))
            assertEquals(style, MapStyle.fromId(style.id))
        }
        assertEquals(true, MapStyle.AUTO.isDark(true))
        assertEquals(false, MapStyle.AUTO.isDark(false))
        assertEquals(true, MapStyle.DARK.isDark(false))
        assertEquals(false, MapStyle.BRIGHT.isDark(true))
        assertEquals(MapStyle.HYBRID, MapStyle.HYBRID.tiles)
    }

    @Test
    fun removedPreferenceFallsBackToLightStyle() {
        assertEquals(MapStyle.BRIGHT, MapStyle.fromId("streets-v2"))
        assertEquals(MapStyle.BRIGHT, MapStyle.fromId("dataviz"))
    }
}
