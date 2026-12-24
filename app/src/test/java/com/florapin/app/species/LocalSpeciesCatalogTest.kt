package com.florapin.app.species

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSpeciesCatalogTest {

    private fun bundledAssetFile(): File {
        val candidates = listOf(
            File("src/main/assets/${LocalSpeciesCatalog.ASSET_FILE_NAME}"),
            File("app/src/main/assets/${LocalSpeciesCatalog.ASSET_FILE_NAME}"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Asset TAXREF introuvable : ${candidates.map { it.absolutePath }}")
    }

    private fun loadBundledCatalog(): LocalSpeciesCatalog =
        bundledAssetFile().inputStream().use { LocalSpeciesCatalog.parseStream(it) }

    @Test
    fun bundledAssetAvoidsGzSuffixStrippedByAapt2() {
        assertFalse(
            "aapt2 renomme/décompresse les assets .gz ; garder une extension brute",
            LocalSpeciesCatalog.ASSET_FILE_NAME.endsWith(".gz"),
        )
        assertTrue(bundledAssetFile().exists())
    }

    @Test
    fun parseStreamSupportsGzipPayloadToo() {
        val raw = "#TAXREF-PLANTS v18\n#f\tRosaceae\nRosa canina\tÉglantier\t0\t\t🌹\n".toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val catalog = LocalSpeciesCatalog.parseStream(ByteArrayInputStream(out.toByteArray()))
        assertEquals(1, catalog.size)
        assertEquals("Rosa canina", catalog.search("eglantier").single().scientificName)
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
