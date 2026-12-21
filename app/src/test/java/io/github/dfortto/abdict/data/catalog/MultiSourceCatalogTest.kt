// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import io.github.dfortto.abdict.data.parser.StarDictParser
import io.github.dfortto.abdict.data.parser.TarBz2StarDictExtractor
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
    fun `WiktionaryCatalogParser parses real KOReader dictionaries_lua blocks with Hugging Face tar_zst URLs`() {
        val dictionariesLua = """
            -- KOReader dictionaries.lua excerpt
            return {
                {
                    name = "German-Spanish Wiktionary",
                    lang_in = "deu",
                    lang_out = "spa",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/es/de-es.tar.zst?download=true",
                },
                {
                    name = "English-Portuguese Wiktionary",
                    lang_in = "eng",
                    lang_out = "por",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/pt/en-pt.tar.zst?download=true",
                },
                {
                    name = "German Wiktionary",
                    lang_in = "deu",
                    lang_out = "deu",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/de/de-de.tar.zst",
                },
                {
                    name = "Japanese-Chinese Wiktionary",
                    lang_in = "jpn",
                    lang_out = "zho",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/zh/ja-zh.tar.zst?download=true",
                },
                -- Deve ser ignorado (não é wiktionary_stardict nem .tar.zst)
                {
                    name = "FreeDict English-German",
                    lang_in = "eng",
                    lang_out = "deu",
                    url = "https://download.freedict.org/dictionaries/eng-deu/1.9/freedict-eng-deu-1.9.stardict.tar.xz",
                },
                {
                    name = "Wiktionary Non-Zstd Checksum",
                    lang_in = "eng",
                    lang_out = "fra",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/SHA256SUMS.txt",
                },
            }
        """.trimIndent()

        val rawBlocks = WiktionaryCatalogParser.parseRawBlocks(dictionariesLua)
        assertEquals(4, rawBlocks.size)
        assertEquals("German-Spanish Wiktionary", rawBlocks[0].name)
        assertEquals("deu", rawBlocks[0].langIn)
        assertEquals("spa", rawBlocks[0].langOut)
        assertEquals(
            "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/es/de-es.tar.zst?download=true",
            rawBlocks[0].url
        )

        val entries = DictionaryCatalogRepository.parseWiktionaryLuaCatalog(
            luaContent = dictionariesLua,
            displayLocale = Locale.ENGLISH
        )
        assertEquals(4, entries.size)

        val deEs = entries.first { it.id == "wiktionary_de_es" }
        assertTrue(deEs.isBilingual)
        assertEquals("German → Spanish", deEs.title)
        assertEquals("de", deEs.sourceLang)
        assertEquals("es", deEs.targetLang)
        assertEquals("Wiktionary", deEs.sourceName)
        assertEquals("CC BY-SA 4.0", deEs.license)
        assertEquals(
            "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/es/de-es.tar.zst?download=true",
            deEs.downloadUrl
        )

        val enPt = entries.first { it.id == "wiktionary_en_pt" }
        assertTrue(enPt.isBilingual)
        assertEquals("English → Portuguese", enPt.title)
        assertTrue(enPt.isPopular)

        val deDe = entries.first { it.id == "wiktionary_de_de" }
        assertFalse(deDe.isBilingual)
        assertEquals("German", deDe.title)

        val jaZh = entries.first { it.id == "wiktionary_ja_zh" }
        assertTrue(jaZh.isBilingual)
        assertEquals("Japanese → Chinese", jaZh.title)
    }

    @Test
    fun `detects tar_zst extension cleanly when URL or filename includes query string download=true`() {
        val hfUrl = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/es/de-es.tar.zst?download=true"
        val fileNameWithQuery = "de-es.tar.zst?download=true"

        assertTrue(WiktionaryCatalogParser.isVerifiedWiktionaryTarZstUrl(hfUrl))
        assertTrue(TarBz2StarDictExtractor.isTarZstFileName(fileNameWithQuery))
        assertTrue(TarBz2StarDictExtractor.isTarZstFileName(hfUrl))
        assertTrue(TarBz2StarDictExtractor.isSupportedTarArchiveFileName(fileNameWithQuery))
        assertTrue(StarDictParser().canParse(fileNameWithQuery, null))

        val entry = CatalogDictionary(
            id = "wiktionary_de_es",
            title = "German → Spanish",
            sourceLang = "de",
            targetLang = "es",
            isBilingual = true,
            sourceName = "Wiktionary",
            source = CatalogSource.WIKTIONARY,
            entryCount = null,
            sizeBytes = null,
            license = "CC BY-SA 4.0",
            downloadUrl = hfUrl,
            version = null,
            isPopular = false,
            popularRank = Int.MAX_VALUE,
            searchText = "de-es german spanish"
        )
        assertEquals("de-es.tar.zst", DictionaryCatalogRepository.archiveFileNameFor(entry))
    }

    @Test
    fun `fetchCatalog prioritizes complete sources above FreeDict and filters tiny FreeDict entries`() = runTest {
        val wiktionaryLua = """
            return {
                {
                    name = "English-Portuguese Wiktionary",
                    lang_in = "eng",
                    lang_out = "por",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/pt/en-pt.tar.zst?download=true",
                },
                {
                    name = "Portuguese-English Wiktionary",
                    lang_in = "por",
                    lang_out = "eng",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/en/pt-en.tar.zst?download=true",
                },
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
                DictionaryCatalogRepository.parseWiktionaryLuaCatalog(wiktionaryLua, locale)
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
    }

    @Test
    fun `fetches KOReader dictionaries_lua with ABdict-Android headers and reuses disk cache on network failure`() = runTest {
        val capturedConnections = mutableListOf<FakeHttpURLConnection>()
        val luaPayload = """
            return {
                {
                    name = "German-Spanish Wiktionary",
                    lang_in = "deu",
                    lang_out = "spa",
                    url = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/es/de-es.tar.zst?download=true",
                },
            }
        """.trimIndent()

        var shouldFailNetwork = false
        val repo = DictionaryCatalogRepository(
            cacheRootProvider = { tempFolder.root },
            connectionOpener = { url ->
                val conn = if (!shouldFailNetwork) {
                    FakeHttpURLConnection(
                        url = url,
                        statusCode = 200,
                        bodyBytes = luaPayload.toByteArray(StandardCharsets.UTF_8)
                    )
                } else {
                    FakeHttpURLConnection(
                        url = url,
                        statusCode = 503,
                        errorToThrowOnConnect = SocketTimeoutException("Connection timed out")
                    )
                }
                capturedConnections.add(conn)
                conn
            },
            freeDictFetcher = { _, _ -> emptyList() }
        )

        // 1. Primeira busca online grava cache em disco
        val firstResult = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)
        assertTrue(firstResult.failedSources.isEmpty())
        assertTrue(firstResult.entries.any { it.id == "wiktionary_de_es" })

        val firstConn = capturedConnections[0]
        assertEquals(DictionaryCatalogRepository.WIKTIONARY_CATALOG_URL, firstConn.url.toString())
        assertEquals("ABdict-Android", firstConn.recordedHeaders["User-Agent"])
        assertEquals(15_000, firstConn.connectTimeout)
        assertEquals(20_000, firstConn.readTimeout)

        // 2. Força refresh com falha de rede -> reutiliza o último cache salvo sem erro
        DictionaryCatalogRepository.clearWiktionaryMemoryCache()
        shouldFailNetwork = true
        val fallbackCachedResult = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)
        assertTrue(fallbackCachedResult.failedSources.isEmpty())
        assertTrue(fallbackCachedResult.entries.any { it.id == "wiktionary_de_es" })
    }

    @Test
    fun `does not emit phantom Wiktionary 404 entries when network fails and no local cache exists`() = runTest {
        val repo = DictionaryCatalogRepository(
            cacheRootProvider = { tempFolder.root },
            connectionOpener = { url ->
                FakeHttpURLConnection(
                    url = url,
                    statusCode = 503,
                    responseMessageText = "Service Unavailable"
                )
            },
            freeDictFetcher = { _, _ -> emptyList() }
        )

        val result = repo.fetchCatalog(forceRefresh = true, displayLocale = Locale.ENGLISH)

        assertEquals(listOf(CatalogSource.WIKTIONARY), result.failedSources)
        // Nenhuma URL Wiktionary fantasma (sem verificação do índice ou cache) deve aparecer
        assertTrue(result.entries.none { it.source == CatalogSource.WIKTIONARY })
        assertTrue(result.entries.any { it.source == CatalogSource.READER_DICT })
    }

    @Test
    fun `DictionaryDownloader follows cross-host 302 and 307 redirects with User-Agent and final Content-Length`() = runTest {
        val expectedPayload = "HUGGINGFACE-ZSTD-STARDICT-BYTES".toByteArray(StandardCharsets.UTF_8)
        val requestedHops = mutableListOf<Pair<String, String?>>()
        val progressEvents = mutableListOf<Pair<Long, Long>>()

        val initialUrl =
            "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/es/de-es.tar.zst?download=true"
        val hop2Url =
            "https://cas-bridge.xethub.hf.co/xet-bridge-us/65a1/de-es.tar.zst?token=abc"
        val hop3FinalUrl =
            "https://cas-bridge.xethub.hf.co/cdn/final/de-es.tar.zst"

        val downloader = DictionaryDownloader(
            connectionOpener = { url ->
                val urlStr = url.toString()
                when (urlStr) {
                    initialUrl -> FakeHttpURLConnection(
                        url = url,
                        statusCode = 302,
                        responseHeaders = mapOf("Location" to hop2Url),
                        onReadResponseCode = { headers ->
                            requestedHops.add(urlStr to headers["User-Agent"])
                        }
                    )

                    hop2Url -> FakeHttpURLConnection(
                        url = url,
                        statusCode = 307,
                        // Testa também resolução de Location relativo via URL(currentUrl, location)
                        responseHeaders = mapOf("Location" to "/cdn/final/de-es.tar.zst"),
                        onReadResponseCode = { headers ->
                            requestedHops.add(urlStr to headers["User-Agent"])
                        }
                    )

                    hop3FinalUrl -> FakeHttpURLConnection(
                        url = url,
                        statusCode = 200,
                        bodyBytes = expectedPayload,
                        onReadResponseCode = { headers ->
                            requestedHops.add(urlStr to headers["User-Agent"])
                        }
                    )

                    else -> throw IOException("Unexpected URL: $urlStr")
                }
            }
        )

        val targetFile = tempFolder.newFile("de-es.tar.zst")
        val downloaded = downloader.downloadToFile(
            downloadUrl = initialUrl,
            destinationFile = targetFile,
            expectedSizeBytes = 0L,
            onProgress = { done, total -> progressEvents.add(done to total) }
        )

        assertArrayEquals(expectedPayload, downloaded.readBytes())
        assertEquals(3, requestedHops.size)
        assertEquals("huggingface.co", URL(requestedHops[0].first).host)
        assertEquals("cas-bridge.xethub.hf.co", URL(requestedHops[1].first).host)
        assertEquals(hop3FinalUrl, requestedHops[2].first)
        assertTrue(requestedHops.all { it.second == "ABdict-Android" })
        // Progresso usa o Content-Length real da resposta final 200 OK
        assertTrue(progressEvents.isNotEmpty())
        assertEquals(expectedPayload.size.toLong(), progressEvents.last().first)
        assertEquals(expectedPayload.size.toLong(), progressEvents.last().second)
    }

    @Test
    fun `DictionaryDownloader reports full URL and HTTP code cleanly on 404 without truncating`() = runTest {
        val brokenUrl = "https://huggingface.co/buckets/xxyzz/wiktionary_stardict/resolve/latest/xx/broken.tar.zst"
        val downloader = DictionaryDownloader(
            connectionOpener = { url ->
                FakeHttpURLConnection(
                    url = url,
                    statusCode = 404,
                    responseMessageText = "Not Found"
                )
            }
        )

        var thrown: IOException? = null
        try {
            downloader.downloadToFile(
                downloadUrl = brokenUrl,
                destinationFile = tempFolder.newFile("broken.tar.zst")
            )
        } catch (ex: IOException) {
            thrown = ex
        }

        assertTrue(thrown != null)
        val msg = thrown!!.message.orEmpty()
        assertTrue(msg.contains("404"))
        assertTrue(msg.contains(brokenUrl))
    }

    private class FakeHttpURLConnection(
        url: URL,
        private val statusCode: Int,
        private val bodyBytes: ByteArray = ByteArray(0),
        private val responseHeaders: Map<String, String> = emptyMap(),
        private val responseMessageText: String = "",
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

        override fun getResponseMessage(): String = responseMessageText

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
