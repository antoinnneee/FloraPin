package com.florapin.app.species

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSpeciesCatalogTest {

    private fun loadBundledCatalog(): LocalSpeciesCatalog {
        val candidates = listOf(
            File("src/main/assets/${LocalSpeciesCatalog.ASSET_FILE_NAME}"),
            File("app/src/main/assets/${LocalSpeciesCatalog.ASSET_FILE_NAME}"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Asset TAXREF introuvable : ${candidates.map { it.absolutePath }}")
        return file.inputStream().use { LocalSpeciesCatalog.parseGzip(it) }
    }

    @Test
    fun bundledCatalogLoadsExpectedVolume() {
        val catalog = loadBundledCatalog()
        assertTrue("Catalogue trop petit : ${catalog.size}", catalog.size > 30_000)
    }

    @Test
    fun searchIgnoresCaseAccentsAndHyphens() {
        val catalog = loadBundledCatalog()
        val results = catalog.search("eglantier")
        assertTrue(results.any { it.scientificName == "Rosa canina" })

        val hyphenResults = catalog.search("reine des pres")
        assertTrue(hyphenResults.any { it.scientificName == "Filipendula ulmaria" })
    }

    @Test
    fun searchMatchesScientificNameAndLocalAlias() {
        val catalog = loadBundledCatalog()
        val bySci = catalog.search("taraxacum off")
        assertEquals("Taraxacum officinale", bySci.first().scientificName)

        val byAlias = catalog.searchMatches("dandelion")
        assertTrue(byAlias.any { it.species.scientificName == "Taraxacum officinale" })
        assertEquals("Dandelion", byAlias.first { it.species.scientificName == "Taraxacum officinale" }.matchedAlias)

        val byCommon = catalog.search("dent de lion")
        assertTrue(byCommon.any { it.scientificName == "Taraxacum dens-leonis" || it.scientificName == "Taraxacum campylodes" })
    }

    @Test
    fun shortQueryReturnsEmptyList() {
        val catalog = loadBundledCatalog()
        assertTrue(catalog.search("r").isEmpty())
        assertTrue(catalog.search("   ").isEmpty())
    }

    @Test
    fun findByNameSupportsScientificAndFreeLocalName() {
        val catalog = loadBundledCatalog()
        val rosa = catalog.findByName("rosa canina")
        assertNotNull(rosa)
        assertEquals("Rosaceae", rosa!!.family)
        assertEquals("🌹", rosa.emoji)

        assertNull(catalog.findByName("Fleur imaginaire du jardin de mamie"))
    }
}
