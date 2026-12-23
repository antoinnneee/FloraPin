package com.florapin.app.detail

import com.florapin.app.species.LocalSpeciesCatalog
import com.florapin.app.species.LocalSpeciesMatch
import java.io.BufferedReader
import java.io.StringReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeciesPickerViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private fun testCatalog(): LocalSpeciesCatalog = LocalSpeciesCatalog.parseReader(
        BufferedReader(
            StringReader(
                """
                #TAXREF-PLANTS v18
                #f	Rosaceae	Papaveraceae
                Rosa canina	Églantier	0	Rosier des chiens	🌹
                Papaver rhoeas	Coquelicot	1	Ponceau	🌸
                """.trimIndent(),
            ),
        ),
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun shortQueryReturnsEmptySuggestions() = runTest {
        val vm = SpeciesPickerViewModel(testDispatcher) { testCatalog() }
        val emitted = mutableListOf<List<LocalSpeciesMatch>>()
        val job = launch { vm.suggestions.collect { emitted.add(it) } }

        vm.onQueryChange("r")
        advanceTimeBy(300)
        advanceUntilIdle()

        assertTrue(emitted.last().isEmpty())
        job.cancel()
    }

    @Test
    fun matchesAccentsAndAliasesLocally() = runTest {
        val vm = SpeciesPickerViewModel(testDispatcher) { testCatalog() }
        val emitted = mutableListOf<List<LocalSpeciesMatch>>()
        val job = launch { vm.suggestions.collect { emitted.add(it) } }

        vm.onQueryChange("eglantier")
        advanceTimeBy(200)
        advanceUntilIdle()

        assertEquals(
            listOf("Rosa canina"),
            emitted.last().map { it.species.scientificName },
        )

        vm.onQueryChange("ponceau")
        advanceTimeBy(200)
        advanceUntilIdle()

        assertEquals(
            listOf("Papaver rhoeas"),
            emitted.last().map { it.species.scientificName },
        )
        assertEquals("Ponceau", emitted.last().first().matchedAlias)

        vm.clear()
        advanceTimeBy(200)
        advanceUntilIdle()
        assertTrue(emitted.last().isEmpty())
        job.cancel()
    }
}
