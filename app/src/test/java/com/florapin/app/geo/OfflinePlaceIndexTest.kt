package com.florapin.app.geo

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflinePlaceIndexTest {

    @Test
    fun resolve_combinesNearbyLocalityWithCommune() {
        val index = OfflinePlaceIndex.fromEntries(
            listOf(
                OfflinePlaceIndex.Entry(44.155, 4.055, OfflinePlaceIndex.KIND_LOCALITY, "L'Abbaye"),
                OfflinePlaceIndex.Entry(44.155, 4.069, OfflinePlaceIndex.KIND_COMMUNE, "Cendras"),
            ),
        )
        assertEquals("L'Abbaye, Cendras", index.resolve(44.1551, 4.0552))
    }

    @Test
    fun resolve_returnsTownDirectlyWhenInCenter() {
        val index = OfflinePlaceIndex.fromEntries(
            listOf(
                OfflinePlaceIndex.Entry(44.155, 4.055, OfflinePlaceIndex.KIND_LOCALITY, "L'Abbaye"),
                OfflinePlaceIndex.Entry(44.155, 4.069, OfflinePlaceIndex.KIND_COMMUNE, "Cendras"),
            ),
        )
        assertEquals("Cendras", index.resolve(44.1551, 4.0691))
    }

    @Test
    fun resolve_avoidsDuplicateSpotAndTownName() {
        val index = OfflinePlaceIndex.fromEntries(
            listOf(
                OfflinePlaceIndex.Entry(44.155, 4.055, OfflinePlaceIndex.KIND_LOCALITY, "Céndras"),
                OfflinePlaceIndex.Entry(44.165, 4.055, OfflinePlaceIndex.KIND_COMMUNE, "Cendras"),
            ),
        )
        assertEquals("Céndras", index.resolve(44.1551, 4.0551))
    }

    @Test
    fun resolve_prefixesNearTownBetweenFiveAndTwentyFiveKm() {
        val index = OfflinePlaceIndex.fromEntries(
            listOf(
                OfflinePlaceIndex.Entry(45.9237, 6.8694, OfflinePlaceIndex.KIND_COMMUNE, "Chamonix-Mont-Blanc"),
            ),
        )
        // ~10 km au nord
        assertEquals("Près de Chamonix-Mont-Blanc", index.resolve(46.0137, 6.8694))
        // > 25 km : laisse la main au repli RegionResolver
        assertNull(index.resolve(46.30, 6.8694))
    }

    @Test
    fun resolveZoneName_prefersTownForWideZoneAndSpotForLocalZone() {
        val index = OfflinePlaceIndex.fromEntries(
            listOf(
                OfflinePlaceIndex.Entry(44.121, 3.581, OfflinePlaceIndex.KIND_NATURAL, "Mont Aigoual"),
                OfflinePlaceIndex.Entry(44.081, 3.642, OfflinePlaceIndex.KIND_COMMUNE, "Valleraugue"),
            ),
        )
        assertEquals("Valleraugue", index.resolveZoneName(44.121, 3.581, spanKm = 18.0))
        assertEquals("Mont Aigoual, Valleraugue", index.resolveZoneName(44.121, 3.581, spanKm = 3.0))
    }

    @Test
    fun bundledAsset_loadsAndResolvesRealPlacesAndLieuxDits() {
        val asset = File("src/main/assets/${OfflinePlaceIndex.ASSET_NAME}").let { direct ->
            if (direct.isFile) direct else File("app/src/main/assets/${OfflinePlaceIndex.ASSET_NAME}")
        }
        assertTrue("Asset manquant : ${asset.absolutePath}", asset.isFile)

        val index = asset.inputStream().use { OfflinePlaceIndex.loadGzip(it) }
        assertTrue("Index trop petit : ${index.size}", index.size > 150_000)

        // Lieu-dit dans le Gard + commune associée
        val cendrasSpot = index.resolve(44.155, 4.055)
        assertNotNull(cendrasSpot)
        assertTrue("Attendu lieu-dit + Cendras, obtenu : $cendrasSpot", cendrasSpot!!.contains("Cendras"))

        // Sommet naturel cévenol + commune
        val aigoual = index.resolve(44.121, 3.581)
        assertNotNull(aigoual)
        assertTrue("Attendu Mont Aigoual, obtenu : $aigoual", aigoual!!.contains("Mont Aigoual"))

        // Grandes villes (France + pays badges FloraPin)
        val paris = index.resolve(48.8566, 2.3522)
        assertNotNull(paris)
        assertTrue("Attendu Paris (sans arrondissement brut), obtenu : $paris", paris!!.endsWith("Paris"))
        assertEquals("Paris", index.resolveZoneName(48.8566, 2.3522, spanKm = 15.0))
        assertEquals("Geneva", index.resolve(46.2044, 6.1432))
        assertEquals("Kyoto", index.resolve(35.0116, 135.7681))

        // Plein océan Atlantique : aucun lieu proche
        assertNull(index.resolve(30.0, -40.0))
    }
}
