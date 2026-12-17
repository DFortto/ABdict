// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

class MultiSourceCatalogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        DictionaryCatalogRepository.clearWiktionaryMemoryCache()
    }

    @Test
    fun `parseWiktionaryReleaseJson parses bilingual en-pt and monolingual de-de tar_zst assets`() {
        val githubReleaseJson = """
            {
              "tag_name": "2026-12-01",
              "author": { "login": "xxyzz", "id": 12345 },
              "assets": [
                {
                  "name": "en-pt.tar.zst",
                  "size": 38797312,
                  "uploader": { "login": "github-actions" },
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
            cacheRootProvider = { tempFolder.root },
            wiktionaryFetcher = { _, locale ->
                DictionaryCatalogRepository.parseWiktionaryReleaseJson(wiktionarySample, locale)
            },
            freeDictFetcher = { _, _ -> freeDictEntries }
        )

        val ptBr = Locale.forLanguageTag("pt-BR")
        val result = repo.fetchCatalog(forceRefresh = true, displayLocale = ptBr)

        assertTrue(result.failedSources.isEmpty())
        assertFalse(result.entries.any { it.id == "freedict_afr_eng" })

        val idxWikiEnPt = result.entries.indexOfFirst { it.id == "wiktionary_en_pt" }
        val idxWikiPtEn = result.entries.indexOfFirst { it.id == "wiktionary_pt_en" }
        val idxReaderPt = result.entries.indexOfFirst { it.id == "readerdict_pt_pt" }
        val idxFreeDictEnPt = result.entries.indexOfFirst { it.id == "freedict_eng_por" }

        assertTrue(idxWikiEnPt >= 0 && idxWikiPtEn >= 0 && idxReaderPt >= 0 && idxFreeDictEnPt >= 0)
        assertTrue(idxWikiEnPt < idxFreeDictEnPt)
        assertTrue(idxWikiPtEn < idxFreeDictEnPt)
        assertTrue(idxReaderPt < idxFreeDictEnPt)

        val bilingual = sortAndFilterCatalog(result.entries, ptBr, CatalogFilter.BILINGUAL)
        assertTrue(bilingual.all { it.isBilingual })
        assertTrue(bilingual.any { it.id == "wiktionary_en_pt" })

        val monolingual = sortAndFilterCatalog(result.entries, ptBr, CatalogFilter.MONOLINGUAL)
        assertTrue(monolingual.all { !it.isBilingual })
        assertEquals("readerdict_pt_pt", monolingual.first().id)
    }

    @Test
    fun `fetchWiktionaryCatalog sends required GitHub headers, timeouts, and supports ETag 304 disk cache`() = runTest {
        val capturedConnections = mutableListOf<FakeHttpURLConnection>()
        val githubJson = """
            {
              "tag_name": "2026-12-10",
              "assets": [
                {
                  "name": "en-pt.tar.zst",
                  "size": 12345678,
                  "browser_download_url": "https://github.com/xxyzz/wiktionary_stardict/releases/download/2026-12-10/en-pt.tar.zst"
                }
              ]
            }
        """.trimIndent()

        var callCount = 0
        val repo = DictionaryCatalogRepository(
            cacheRootProvider = { tempFolder.root },
            connectionOpener = { url ->
                callCount++
                val conn = if (callCount == 1) {
                    FakeHttpURLConnection(
                        url = url,
                        statusCode = 200,
                        bodyBytes = githubJson.toByteArray(StandardCharsets.UTF_8),
                        responseHeaders = mapOf("ETag" to "\"etag-v1\"")
                    )
                } else {
                    FakeHttpURLConnection(
                        url = url,
                        statusCode = 304,
                        bodyBytes = ByteArray(0)
                    )
                }
                capturedConnections.add(conn)
                conn
            },
            freeDictFetcher = { _, _ -> emptyList() }
        )

        val firstResult = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)
        assertTrue(firstResult.failedSources.isEmpty())
        assertTrue(firstResult.entries.any { it.id == "wiktionary_en_pt" && it.sizeBytes == 12_345_678L })

        val firstConn = capturedConnections[0]
        assertEquals("ABdict-Android", firstConn.recordedHeaders["User-Agent"])
        assertEquals("application/vnd.github+json", firstConn.recordedHeaders["Accept"])
        assertEquals("2022-11-28", firstConn.recordedHeaders["X-GitHub-Api-Version"])
        assertEquals(15_000, firstConn.connectTimeout)
        assertEquals(30_000, firstConn.readTimeout)
        assertTrue(firstConn.instanceFollowRedirects)

        // Segunda chamada forçada deve enviar If-None-Match e reaproveitar o cache em disco via HTTP 304
        DictionaryCatalogRepository.clearWiktionaryMemoryCache()
        val secondResult = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)
        assertTrue(secondResult.failedSources.isEmpty())
        assertEquals("\"etag-v1\"", capturedConnections[1].recordedHeaders["If-None-Match"])
        assertTrue(secondResult.entries.any { it.id == "wiktionary_en_pt" && it.sizeBytes == 12_345_678L })
    }

    @Test
    fun `activates curated direct download fallback on GitHub HTTP 403 without showing partial error`() = runTest {
        val capturedHeaders = mutableListOf<Map<String, String>>()
        val repo = DictionaryCatalogRepository(
            cacheRootProvider = { tempFolder.root },
            connectionOpener = { url ->
                FakeHttpURLConnection(
                    url = url,
                    statusCode = 403,
                    bodyBytes = """{"message":"API rate limit exceeded"}""".toByteArray(StandardCharsets.UTF_8)
                ).also { conn ->
                    capturedHeaders.add(conn.recordedHeaders)
                }
            },
            freeDictFetcher = { _, _ -> emptyList() }
        )

        val result = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)

        // Nenhuma fonte marcada como falha -> sem banner de erro parcial ao usuário
        assertTrue(result.failedSources.isEmpty())
        assertEquals("ABdict-Android", capturedHeaders.first()["User-Agent"])

        val wikiEntries = result.entries.filter { it.source == CatalogSource.WIKTIONARY }
        assertEquals(DictionaryCatalogRepository.WIKTIONARY_FALLBACK_PAIRS.size, wikiEntries.size)

        val enPt = wikiEntries.first { it.id == "wiktionary_en_pt" }
        assertEquals(
            "https://github.com/xxyzz/wiktionary_stardict/releases/latest/download/en-pt.tar.zst",
            enPt.downloadUrl
        )
        val ptPt = wikiEntries.first { it.id == "wiktionary_pt_pt" }
        assertEquals(
            "https://github.com/xxyzz/wiktionary_stardict/releases/latest/download/pt-pt.tar.zst",
            ptPt.downloadUrl
        )
    }

    @Test
    fun `activates curated direct download fallback on GitHub timeout without showing partial error`() = runTest {
        val repo = DictionaryCatalogRepository(
            cacheRootProvider = { tempFolder.root },
            connectionOpener = { url ->
                FakeHttpURLConnection(
                    url = url,
                    statusCode = 200,
                    errorToThrowOnConnect = SocketTimeoutException("Read timed out")
                )
            },
            freeDictFetcher = { _, _ -> emptyList() }
        )

        val result = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)

        assertTrue(result.failedSources.isEmpty())
        val wikiEntries = result.entries.filter { it.source == CatalogSource.WIKTIONARY }
        assertEquals(DictionaryCatalogRepository.WIKTIONARY_FALLBACK_PAIRS.size, wikiEntries.size)
        assertTrue(
            wikiEntries.all {
                it.downloadUrl.startsWith("https://github.com/xxyzz/wiktionary_stardict/releases/latest/download/") &&
                    it.downloadUrl.endsWith(".tar.zst")
            }
        )
    }

    @Test
    fun `downloadArchive resolves cross-host redirects and sends ABdict-Android User-Agent on every hop`() = runTest {
        val expectedPayload = "ZSTD-STARDICT-ARCHIVE-CONTENT".toByteArray(StandardCharsets.UTF_8)
        val requestedHops = mutableListOf<Pair<String, String?>>()

        val repo = DictionaryCatalogRepository(
            cacheRootProvider = { tempFolder.root },
            connectionOpener = { url ->
                val urlStr = url.toString()
                when {
                    urlStr == "https://github.com/xxyzz/wiktionary_stardict/releases/latest/download/en-pt.tar.zst" -> {
                        FakeHttpURLConnection(
                            url = url,
                            statusCode = 302,
                            responseHeaders = mapOf(
                                "Location" to "https://objects.githubusercontent.com/github-production-release-asset/en-pt.tar.zst"
                            ),
                            onReadResponseCode = { headers ->
                                requestedHops.add(urlStr to headers["User-Agent"])
                            }
                        )
                    }
                    urlStr == "https://objects.githubusercontent.com/github-production-release-asset/en-pt.tar.zst" -> {
                        FakeHttpURLConnection(
                            url = url,
                            statusCode = 307,
                            responseHeaders = mapOf(
                                "Location" to "https://release-assets.githubusercontent.com/final/en-pt.tar.zst"
                            ),
                            onReadResponseCode = { headers ->
                                requestedHops.add(urlStr to headers["User-Agent"])
                            }
                        )
                    }
                    urlStr == "https://release-assets.githubusercontent.com/final/en-pt.tar.zst" -> {
                        FakeHttpURLConnection(
                            url = url,
                            statusCode = 200,
                            bodyBytes = expectedPayload,
                            onReadResponseCode = { headers ->
                                requestedHops.add(urlStr to headers["User-Agent"])
                            }
                        )
                    }
                    else -> throw IOException("Unexpected URL: $urlStr")
                }
            }
        )

        val targetFile = tempFolder.newFile("en-pt.tar.zst")
        val downloaded = repo.downloadArchive(
            downloadUrl = "https://github.com/xxyzz/wiktionary_stardict/releases/latest/download/en-pt.tar.zst",
            destinationFile = targetFile
        )

        assertArrayEquals(expectedPayload, downloaded.readBytes())
        assertEquals(3, requestedHops.size)
        assertEquals("github.com", URL(requestedHops[0].first).host)
        assertEquals("objects.githubusercontent.com", URL(requestedHops[1].first).host)
        assertEquals("release-assets.githubusercontent.com", URL(requestedHops[2].first).host)
        assertTrue(requestedHops.all { it.second == "ABdict-Android" })
    }

    @Test
    fun `fetchCatalog degrades gracefully when FreeDict remote source fails`() = runTest {
        val repo = DictionaryCatalogRepository(
            cacheRootProvider = { tempFolder.root },
            connectionOpener = { url ->
                FakeHttpURLConnection(url = url, statusCode = 403)
            },
            freeDictFetcher = { _, _ -> throw IOException("FreeDict temporarily unreachable") }
        )

        val result = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)

        assertEquals(listOf(CatalogSource.FREEDICT), result.failedSources)
        assertTrue(result.entries.any { it.source == CatalogSource.WIKTIONARY })
        assertTrue(result.entries.any { it.source == CatalogSource.READER_DICT })
    }

    private class FakeHttpURLConnection(
        url: URL,
        private val statusCode: Int,
        private val bodyBytes: ByteArray = ByteArray(0),
        private val responseHeaders: Map<String, String> = emptyMap(),
        private val errorToThrowOnConnect: IOException? = null,
        private val onReadResponseCode: (Map<String, String>) -> Unit = {}
    ) : HttpURLConnection(url) {

        val recordedHeaders = LinkedHashMap<String, String>()

        override fun setRequestProperty(key: String?, value: String?) {
            if (key != null && value != null) {
                recordedHeaders[key] = value
            }
            super.setRequestProperty(key, value)
        }

        override fun getResponseCode(): Int {
            onReadResponseCode(recordedHeaders)
            errorToThrowOnConnect?.let { throw it }
            return statusCode
        }

        override fun getHeaderField(name: String?): String? {
            if (name == null) return null
            return responseHeaders.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
        }

        override fun getContentLengthLong(): Long = bodyBytes.size.toLong()

        override fun getInputStream(): InputStream {
            errorToThrowOnConnect?.let { throw it }
            return ByteArrayInputStream(bodyBytes)
        }

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
    }
}
