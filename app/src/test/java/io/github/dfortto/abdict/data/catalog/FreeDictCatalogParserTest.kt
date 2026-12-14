// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class FreeDictCatalogParserTest {

    @Test
    fun `parseCatalogJson filters only stardict releases and extracts metadata accurately`() {
        val sampleJson = """
            [
              {
                "name": "afr-deu",
                "edition": "0.3.2",
                "headwords": "3800",
                "sourceURL": "https://freedict.org/",
                "releases": [
                  {
                    "platform": "dictd",
                    "size": "120000",
                    "URL": "https://download.freedict.org/dictionaries/afr-deu/0.3.2/freedict-afr-deu-0.3.2.dictd.tar.xz",
                    "version": "0.3.2"
                  }
                ]
              },
              {
                "name": "eng-deu",
                "edition": "1.9-fd1",
                "headwords": 152340,
                "license": "GNU General Public License v3.0",
                "releases": [
                  {
                    "platform": "dictd",
                    "size": 12000000,
                    "URL": "https://download.freedict.org/dictionaries/eng-deu/1.9-fd1/freedict-eng-deu-1.9-fd1.dictd.tar.xz",
                    "version": "1.9-fd1"
                  },
                  {
                    "platform": "stardict",
                    "size": "14680064",
                    "date": "2024-02-10",
                    "URL": "https://download.freedict.org/dictionaries/eng-deu/1.9-fd1/freedict-eng-deu-1.9-fd1.stardict.tar.xz",
                    "version": "1.9-fd1"
                  }
                ]
              },
              {
                "name": "eng-por",
                "edition": "2024.10.10",
                "headwords": "41200",
                "sourceURL": "https://www.wikdict.com/en-pt",
                "releases": [
                  {
                    "platform": "stardict",
                    "size": 2621440,
                    "date": "2024-10-10",
                    "URL": "https://download.freedict.org/dictionaries/eng-por/2024.10.10/freedict-eng-por-2024.10.10.stardict.tar.xz",
                    "version": "2024.10.10"
                  }
                ]
              },
              {
                "software": "freedict-tools",
                "version": "0.6.0"
              }
            ]
        """.trimIndent()

        val entries = FreeDictCatalogRepository.parseCatalogJson(sampleJson, Locale.ENGLISH)

        // Apenas eng-por e eng-deu possuem release stardict (afr-deu e software são ignorados)
        assertEquals(2, entries.size)

        val engPor = entries[0]
        assertEquals("eng-por", engPor.pairCode)
        assertEquals("English → Portuguese", engPor.displayTitle)
        assertEquals(41_200, engPor.headwords)
        assertEquals(2_621_440L, engPor.sizeBytes)
        assertEquals("2.5", engPor.formattedSizeMb())
        assertEquals("CC BY-SA 3.0", engPor.license)
        assertTrue(engPor.downloadUrl.endsWith(".stardict.tar.xz"))
        assertTrue(engPor.isPopular)

        val engDeu = entries[1]
        assertEquals("eng-deu", engDeu.pairCode)
        assertEquals("English → German", engDeu.displayTitle)
        assertEquals(152_340, engDeu.headwords)
        assertEquals(14_680_064L, engDeu.sizeBytes)
        assertEquals("14.0", engDeu.formattedSizeMb())
        assertEquals("GPLv3", engDeu.license)
        assertTrue(engDeu.isPopular)
    }

    @Test
    fun `parseCatalogJson prioritizes popular language pairs in exact order before remaining dictionaries`() {
        val sampleJson = """
            [
              {
                "name": "ces-eng",
                "headwords": "800",
                "releases": [
                  { "platform": "stardict", "size": 50000, "URL": "https://download.freedict.org/ces-eng.tar.xz" }
                ]
              },
              {
                "name": "deu-por",
                "headwords": "21000",
                "releases": [
                  { "platform": "stardict", "size": 950000, "URL": "https://download.freedict.org/deu-por.tar.xz" }
                ]
              },
              {
                "name": "afr-deu",
                "headwords": "3800",
                "releases": [
                  { "platform": "stardict", "size": 180000, "URL": "https://download.freedict.org/afr-deu.tar.xz" }
                ]
              },
              {
                "name": "spa-eng",
                "headwords": "35000",
                "releases": [
                  { "platform": "stardict", "size": 1500000, "URL": "https://download.freedict.org/spa-eng.tar.xz" }
                ]
              },
              {
                "name": "eng-deu",
                "headwords": "150000",
                "releases": [
                  { "platform": "stardict", "size": 12000000, "URL": "https://download.freedict.org/eng-deu.tar.xz" }
                ]
              },
              {
                "name": "eng-por",
                "headwords": "41000",
                "releases": [
                  { "platform": "stardict", "size": 2400000, "URL": "https://download.freedict.org/eng-por.tar.xz" }
                ]
              },
              {
                "name": "eng-spa",
                "headwords": "49000",
                "releases": [
                  { "platform": "stardict", "size": 2800000, "URL": "https://download.freedict.org/eng-spa.tar.xz" }
                ]
              }
            ]
        """.trimIndent()

        val entries = FreeDictCatalogRepository.parseCatalogJson(sampleJson, Locale.ENGLISH)

        assertEquals(
            listOf("eng-por", "eng-spa", "spa-eng", "eng-deu", "deu-por", "afr-deu", "ces-eng"),
            entries.map { it.pairCode }
        )

        val popularEntries = entries.filter { it.isPopular }
        val otherEntries = entries.filterNot { it.isPopular }
        assertEquals(listOf("eng-por", "eng-spa", "spa-eng", "eng-deu", "deu-por"), popularEntries.map { it.pairCode })
        assertEquals(listOf("afr-deu", "ces-eng"), otherEntries.map { it.pairCode })
    }

    @Test
    fun `search filtering and installed detection match language names and Room codes`() {
        val sampleJson = """
            [
              {
                "name": "eng-deu",
                "headwords": "90000",
                "releases": [
                  { "platform": "stardict", "size": 5242880, "URL": "https://download.freedict.org/eng-deu.stardict.tar.xz" }
                ]
              },
              {
                "name": "eng-fra",
                "headwords": "85000",
                "releases": [
                  { "platform": "stardict", "size": 4194304, "URL": "https://download.freedict.org/eng-fra.stardict.tar.xz" }
                ]
              }
            ]
        """.trimIndent()

        val entries = FreeDictCatalogRepository.parseCatalogJson(sampleJson, Locale.ENGLISH)
        val germanFiltered = FreeDictCatalogUiState(
            entries = entries,
            searchQuery = "German"
        ).filteredEntries
        assertEquals(listOf("eng-deu"), germanFiltered.map { it.pairCode })

        val frenchFiltered = FreeDictCatalogUiState(
            entries = entries,
            searchQuery = "french"
        ).filteredEntries
        assertEquals(listOf("eng-fra"), frenchFiltered.map { it.pairCode })

        val installedList = listOf(
            DictionaryEntity(
                id = 1L,
                code = "freedict_eng_deu",
                title = "English → German",
                sourceLanguage = "eng",
                targetLanguage = "deu",
                entryCount = 90_000,
                displayOrder = 1
            )
        )
        assertTrue(entries.first { it.pairCode == "eng-deu" }.matchesInstalled(installedList))
        assertFalse(entries.first { it.pairCode == "eng-fra" }.matchesInstalled(installedList))
    }
}
