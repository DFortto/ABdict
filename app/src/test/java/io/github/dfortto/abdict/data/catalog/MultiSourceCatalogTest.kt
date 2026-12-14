// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Locale

class MultiSourceCatalogTest {

    @Test
    fun `parseWiktionaryReleaseJson parses bilingual en-pt and monolingual de-de tar_zst assets`() {
        val githubReleaseJson = """
            {
              "tag_name": "2026-12-01",
              "assets": [
                {
                  "name": "en-pt.tar.zst",
                  "size": 38797312,
                  "browser_download_url": "https://github.com/xxyzz/wiktionary_stardict/releases/download/2026-12-01/en-pt.tar.zst"
                },
                {
                  "name": "de-de.tar.zst",
                  "size": 52428800,
                  "browser_download_url": "https://github.com/xxyzz/wiktionary_stardict/releases/download/2026-12-01/de-de.tar.zst"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 1024,
                  "browser_download_url": "https://github.com/xxyzz/wiktionary_stardict/releases/download/2026-12-01/SHA256SUMS.txt"
                }
              ]
            }
        """.trimIndent()

        val entries = DictionaryCatalogRepository.parseWiktionaryReleaseJson(
            jsonText = githubReleaseJson,
            displayLocale = Locale.ENGLISH
        )

        assertEquals(2, entries.size)

        val enPt = entries.first { it.id == "wiktionary_en_pt" }
        assertTrue(enPt.isBilingual)
        assertEquals("English → Portuguese", enPt.title)
        assertEquals("en", enPt.sourceLang)
        assertEquals("pt", enPt.targetLang)
        assertEquals("Wiktionary", enPt.sourceName)
        assertEquals("CC BY-SA 4.0", enPt.license)
        assertEquals(38_797_312L, enPt.sizeBytes)
        assertTrue(enPt.isLargeDownload)
        assertTrue(enPt.isPopular)

        val deDe = entries.first { it.id == "wiktionary_de_de" }
        assertFalse(deDe.isBilingual)
        assertEquals("German", deDe.title)
        assertEquals("de", deDe.sourceLang)
        assertEquals("de", deDe.targetLang)
        assertEquals("Wiktionary", deDe.sourceName)
        assertEquals("CC BY-SA 4.0", deDe.license)
        assertEquals("50.0", deDe.formattedSizeMb())
    }

    @Test
    fun `fetchCatalog prioritizes complete sources above FreeDict and filters tiny FreeDict entries`() = runTest {
        val wiktionarySample = """
            {
              "tag_name": "v2026",
              "assets": [
                {
                  "name": "en-pt.tar.zst",
                  "size": 35000000,
                  "browser_download_url": "https://github.com/xxyzz/wiktionary_stardict/releases/download/v2026/en-pt.tar.zst"
                },
                {
                  "name": "pt-en.tar.zst",
                  "size": 25000000,
                  "browser_download_url": "https://github.com/xxyzz/wiktionary_stardict/releases/download/v2026/pt-en.tar.zst"
                }
              ]
            }
        """.trimIndent()

        val freeDictEntries = listOf(
            FreeDictCatalogEntry(
                pairCode = "eng-por",
                sourceCode = "eng",
                targetCode = "por",
                sourceLanguageName = "English",
                targetLanguageName = "Portuguese",
                displayTitle = "English → Portuguese",
                headwords = 41_200,
                license = "CC BY-SA 3.0",
                sizeBytes = 2_400_000L,
                downloadUrl = "https://download.freedict.org/eng-por.stardict.tar.xz",
                version = "2024.10.10",
                isPopular = true,
                popularRank = 0,
                searchText = "eng-por english portuguese"
            ),
            // Dicionário FreeDict muito pequeno (< 5.000 verbetes) deve ser filtrado
            FreeDictCatalogEntry(
                pairCode = "afr-eng",
                sourceCode = "afr",
                targetCode = "eng",
                sourceLanguageName = "Afrikaans",
                targetLanguageName = "English",
                displayTitle = "Afrikaans → English",
                headwords = 850,
                license = "GPL",
                sizeBytes = 64_000L,
                downloadUrl = "https://download.freedict.org/afr-eng.stardict.tar.xz",
                version = "0.1",
                isPopular = false,
                popularRank = Int.MAX_VALUE,
                searchText = "afr-eng afrikaans english"
            )
        )

        val repo = DictionaryCatalogRepository(
            wiktionaryFetcher = { _, locale ->
                DictionaryCatalogRepository.parseWiktionaryReleaseJson(wiktionarySample, locale)
            },
            freeDictFetcher = { _, _ -> freeDictEntries }
        )

        val ptBr = Locale.forLanguageTag("pt-BR")
        val result = repo.fetchCatalog(forceRefresh = true, displayLocale = ptBr)

        assertTrue(result.failedSources.isEmpty())
        // FreeDict pequeno (< 5.000) foi removido
        assertFalse(result.entries.any { it.id == "freedict_afr_eng" })

        // Wiktionary en-pt, Wiktionary pt-en e reader.dict pt devem aparecer ANTES de FreeDict eng-por em pt-BR
        val idxWikiEnPt = result.entries.indexOfFirst { it.id == "wiktionary_en_pt" }
        val idxWikiPtEn = result.entries.indexOfFirst { it.id == "wiktionary_pt_en" }
        val idxReaderPt = result.entries.indexOfFirst { it.id == "readerdict_pt_pt" }
        val idxFreeDictEnPt = result.entries.indexOfFirst { it.id == "freedict_eng_por" }

        assertTrue(idxWikiEnPt >= 0 && idxWikiPtEn >= 0 && idxReaderPt >= 0 && idxFreeDictEnPt >= 0)
        assertTrue(idxWikiEnPt < idxFreeDictEnPt)
        assertTrue(idxWikiPtEn < idxFreeDictEnPt)
        assertTrue(idxReaderPt < idxFreeDictEnPt)

        // Filtros Bilingual e Monolingual
        val bilingual = sortAndFilterCatalog(result.entries, ptBr, CatalogFilter.BILINGUAL)
        assertTrue(bilingual.all { it.isBilingual })
        assertTrue(bilingual.any { it.id == "wiktionary_en_pt" })

        val monolingual = sortAndFilterCatalog(result.entries, ptBr, CatalogFilter.MONOLINGUAL)
        assertTrue(monolingual.all { !it.isBilingual })
        assertEquals("readerdict_pt_pt", monolingual.first().id)
    }

    @Test
    fun `fetchCatalog degrades gracefully when one remote source fails`() = runTest {
        val freeDictSample = listOf(
            FreeDictCatalogEntry(
                pairCode = "eng-spa",
                sourceCode = "eng",
                targetCode = "spa",
                sourceLanguageName = "English",
                targetLanguageName = "Spanish",
                displayTitle = "English → Spanish",
                headwords = 48_000,
                license = "GPL",
                sizeBytes = 3_100_000L,
                downloadUrl = "https://download.freedict.org/eng-spa.stardict.tar.xz",
                version = "1.0",
                isPopular = true,
                popularRank = 2,
                searchText = "eng-spa english spanish"
            )
        )

        // Simula rate limit do GitHub (Wiktionary falha), mas FreeDict e reader.dict continuam funcionando
        val repo = DictionaryCatalogRepository(
            wiktionaryFetcher = { _, _ -> throw IOException("GitHub API returned HTTP 403") },
            freeDictFetcher = { _, _ -> freeDictSample }
        )

        val result = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)

        assertEquals(listOf(CatalogSource.WIKTIONARY), result.failedSources)
        assertTrue(result.entries.any { it.source == CatalogSource.READER_DICT })
        assertTrue(result.entries.any { it.id == "freedict_eng_spa" })
    }
}
