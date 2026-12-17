// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import io.github.dfortto.abdict.data.SafeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.Reader
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * Agregador multi-fonte de dicionários gratuitos e open-source em formato StarDict:
 * 1. **Wiktionary StarDict** (`xxyzz/wiktionary_stardict`, `.tar.zst`, bilíngues e monolíngues completos)
 *    - Usa cabeçalhos oficiais da API do GitHub (`User-Agent: ABdict-Android`, `Accept`, `X-GitHub-Api-Version`),
 *      parsing em streaming sem sobrecarga de RAM, cache em disco de 24h com `ETag`/`If-None-Match`
 *      e fallback direto imune a rate limit (`releases/latest/download/{pair}.tar.zst`).
 * 2. **reader.dict** (`reader-dict.com`, `.zip`, monolíngues curados)
 * 3. **FreeDict** (`freedict.org/freedict-database.json`, `.tar.xz`, filtrado para >= 5.000 verbetes)
 */
class DictionaryCatalogRepository(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") },
    private val connectionOpener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val freeDictRepository: FreeDictCatalogRepository = FreeDictCatalogRepository(
        cacheRootProvider = cacheRootProvider,
        connectionOpener = connectionOpener
    ),
    private val wiktionaryFetcher: suspend (forceRefresh: Boolean, displayLocale: Locale) -> List<CatalogDictionary> = { force, locale ->
        fetchWiktionaryCatalog(
            cacheRootProvider = cacheRootProvider,
            forceRefresh = force,
            displayLocale = locale,
            connectionOpener = connectionOpener
        )
    },
    private val freeDictFetcher: suspend (forceRefresh: Boolean, displayLocale: Locale) -> List<FreeDictCatalogEntry> = { force, locale ->
        freeDictRepository.fetchCatalog(forceRefresh = force, displayLocale = locale)
    },
    private val minFreeDictHeadwords: Int = DEFAULT_MIN_FREEDICT_HEADWORDS
) {

    suspend fun fetchCatalog(
        forceRefresh: Boolean = false,
        displayLocale: Locale = Locale.getDefault()
    ): CatalogFetchResult = coroutineScope {
        val wiktionaryDeferred = async(Dispatchers.IO) {
            runCatching { wiktionaryFetcher(forceRefresh, displayLocale) }
        }
        val freeDictDeferred = async(Dispatchers.IO) {
            runCatching { freeDictFetcher(forceRefresh, displayLocale) }
        }

        val readerDictEntries = buildReaderDictCuratedEntries(displayLocale)
        val wiktionaryResult = wiktionaryDeferred.await()
        val freeDictResult = freeDictDeferred.await()

        val failedSources = mutableListOf<CatalogSource>()
        val wiktionaryEntries = wiktionaryResult.getOrElse { error ->
            SafeLog.w(
                "Falha no carregador Wiktionary; ativando lista fallback direta sem erro ao usuário.",
                error
            )
            buildWiktionaryFallbackEntries(displayLocale)
        }.ifEmpty {
            buildWiktionaryFallbackEntries(displayLocale)
        }
        val freeDictEntries = freeDictResult.getOrElse { error ->
            SafeLog.w("Falha ao carregar catálogo FreeDict.", error)
            failedSources.add(CatalogSource.FREEDICT)
            emptyList()
        }.filter { entry ->
            entry.headwords >= minFreeDictHeadwords
        }.map { entry ->
            entry.toCatalogDictionary()
        }

        val combined = ArrayList<CatalogDictionary>(
            wiktionaryEntries.size + readerDictEntries.size + freeDictEntries.size
        ).apply {
            addAll(wiktionaryEntries)
            addAll(readerDictEntries)
            addAll(freeDictEntries)
        }

        val sorted = sortAndFilterCatalog(
            entries = combined,
            locale = displayLocale,
            filter = CatalogFilter.ALL
        )

        CatalogFetchResult(
            entries = sorted,
            failedSources = failedSources
        )
    }

    suspend fun downloadArchive(
        downloadUrl: String,
        destinationFile: File,
        expectedSizeBytes: Long = 0L,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = freeDictRepository.downloadArchive(
        downloadUrl = downloadUrl,
        destinationFile = destinationFile,
        expectedSizeBytes = expectedSizeBytes,
        onProgress = onProgress
    )

    companion object {
        const val WIKTIONARY_LATEST_RELEASE_URL =
            "https://api.github.com/repos/xxyzz/wiktionary_stardict/releases/latest"
        const val WIKTIONARY_DIRECT_DOWNLOAD_PREFIX =
            "https://github.com/xxyzz/wiktionary_stardict/releases/latest/download/"
        const val WIKTIONARY_CACHE_FILENAME = "wiktionary_catalog_cache.json"
        private const val WIKTIONARY_ETAG_FILENAME = "wiktionary_catalog_cache.etag"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val USER_AGENT = "ABdict-Android"
        const val GITHUB_ACCEPT_HEADER = "application/vnd.github+json"
        const val GITHUB_API_VERSION_HEADER = "2022-11-28"
        const val DEFAULT_MIN_FREEDICT_HEADWORDS = 5_000

        /**
         * Ordem de prioridade dos pares mais procurados (ISO-639-1) aplicada sobre todas as fontes.
         */
        val POPULAR_ISO1_PAIRS: List<String> = listOf(
            "en-pt", "pt-en",
            "en-es", "es-en",
            "en-fr", "fr-en",
            "en-de", "de-en",
            "en-it", "it-en",
            "en-ru", "ru-en",
            "en-ja", "ja-en",
            "en-zh", "zh-en",
            "en-ar", "en-hi",
            "es-pt", "pt-es",
            "fr-pt", "pt-fr",
            "de-pt", "pt-de",
            // Monolíngues mais buscados
            "pt-pt", "en-en", "es-es", "fr-fr", "de-de", "it-it", "ru-ru", "el-el", "sv-sv", "ca-ca"
        )

        private val POPULAR_ISO1_RANK: Map<String, Int> = POPULAR_ISO1_PAIRS
            .withIndex()
            .associate { (idx, pair) -> pair to idx }

        /**
         * Lista curada embutida para fallback direto sem API do GitHub (imune ao rate limit de 60 req/h),
         * apontando para `releases/latest/download/{pair}.tar.zst`.
         */
        val WIKTIONARY_FALLBACK_PAIRS: List<String> = listOf(
            "en-pt", "pt-en",
            "en-es", "es-en",
            "en-fr", "fr-en",
            "en-de", "de-en",
            "en-it", "it-en",
            "en-ru", "ru-en",
            "en-ja", "ja-en",
            "en-zh", "zh-en",
            "es-pt", "pt-es",
            "fr-pt", "pt-fr",
            "de-pt", "pt-de",
            "en-en", "pt-pt", "es-es", "fr-fr", "de-de", "it-it"
        )

        /**
         * Lista curada de dicionários monolíngues gratuitos do projeto open-source reader.dict.
         */
        val CURATED_READER_DICT_LANGS: List<String> = listOf(
            "pt", "en", "es", "fr", "de", "it", "ru", "el", "sv", "ca"
        )

        private val WIKTIONARY_ASSET_REGEX = Regex(
            pattern = """^([a-z]{2,3}(?:_[a-z]{2})?)-([a-z]{2,3}(?:_[a-z]{2})?)\.(tar\.zst|tzst|tar\.xz|tar\.bz2|tar\.gz|zip)$""",
            option = RegexOption.IGNORE_CASE
        )

        @Volatile
        private var wiktionaryMemoryCache: List<CatalogDictionary>? = null

        @Volatile
        private var wiktionaryCacheLocaleTag: String? = null

        @Volatile
        private var wiktionaryCacheTimestampMs: Long = 0L

        internal fun clearWiktionaryMemoryCache() {
            wiktionaryMemoryCache = null
            wiktionaryCacheLocaleTag = null
            wiktionaryCacheTimestampMs = 0L
        }

        internal suspend fun fetchWiktionaryCatalog(
            cacheRootProvider: () -> File,
            forceRefresh: Boolean,
            displayLocale: Locale,
            connectionOpener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
        ): List<CatalogDictionary> = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val localeTag = displayLocale.toLanguageTag()
            val cacheDir = cacheRootProvider()
            val diskFile = File(cacheDir, WIKTIONARY_CACHE_FILENAME)
            val etagFile = File(cacheDir, WIKTIONARY_ETAG_FILENAME)

            if (!forceRefresh) {
                val cachedMem = wiktionaryMemoryCache
                if (cachedMem != null &&
                    wiktionaryCacheLocaleTag == localeTag &&
                    (now - wiktionaryCacheTimestampMs) < CACHE_TTL_MS
                ) {
                    return@withContext cachedMem
                }

                if (diskFile.isFile && (now - diskFile.lastModified()) < CACHE_TTL_MS) {
                    val parsedDisk = readWiktionaryEntriesFromDiskFile(diskFile, displayLocale)
                    if (!parsedDisk.isNullOrEmpty()) {
                        wiktionaryMemoryCache = parsedDisk
                        wiktionaryCacheLocaleTag = localeTag
                        wiktionaryCacheTimestampMs = now
                        return@withContext parsedDisk
                    }
                }
            }

            val existingEtag = if (diskFile.isFile && etagFile.isFile) {
                runCatching { etagFile.readText(StandardCharsets.UTF_8).trim() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
            } else {
                null
            }

            try {
                val fetched = fetchWiktionaryFromGitHubApi(
                    urlString = WIKTIONARY_LATEST_RELEASE_URL,
                    diskCacheFile = diskFile,
                    etagFile = etagFile,
                    ifNoneMatch = existingEtag,
                    displayLocale = displayLocale,
                    nowMs = now,
                    connectionOpener = connectionOpener
                )
                if (fetched.isNotEmpty()) {
                    wiktionaryMemoryCache = fetched
                    wiktionaryCacheLocaleTag = localeTag
                    wiktionaryCacheTimestampMs = now
                    return@withContext fetched
                }
                SafeLog.w("GitHub API para xxyzz/wiktionary_stardict retornou 0 assets StarDict válidos.")
            } catch (throwable: Throwable) {
                if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                SafeLog.w(
                    "Wiktionary GitHub API indisponível (${throwable.javaClass.simpleName}: ${throwable.message}); " +
                        "tentando cache em disco ou fallback direto.",
                    throwable
                )
            }

            // Fallback 1: reutiliza cache em disco mesmo expirado se estiver íntegro.
            if (diskFile.isFile) {
                val staleDiskEntries = readWiktionaryEntriesFromDiskFile(diskFile, displayLocale)
                if (!staleDiskEntries.isNullOrEmpty()) {
                    wiktionaryMemoryCache = staleDiskEntries
                    wiktionaryCacheLocaleTag = localeTag
                    wiktionaryCacheTimestampMs = now
                    return@withContext staleDiskEntries
                }
            }

            // Fallback 2: lista curada embutida com links diretos do GitHub Releases (sem rate limit de API).
            buildWiktionaryFallbackEntries(displayLocale)
        }

        private suspend fun fetchWiktionaryFromGitHubApi(
            urlString: String,
            diskCacheFile: File,
            etagFile: File,
            ifNoneMatch: String?,
            displayLocale: Locale,
            nowMs: Long,
            connectionOpener: (URL) -> HttpURLConnection
        ): List<CatalogDictionary> {
            coroutineContext.ensureActive()
            val connection = connectionOpener(URL(urlString)).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", GITHUB_ACCEPT_HEADER)
                setRequestProperty("X-GitHub-Api-Version", GITHUB_API_VERSION_HEADER)
                if (!ifNoneMatch.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", ifNoneMatch)
                }
            }

            return try {
                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_NOT_MODIFIED && diskCacheFile.isFile) {
                    runCatching { diskCacheFile.setLastModified(nowMs) }
                    return readWiktionaryEntriesFromDiskFile(diskCacheFile, displayLocale).orEmpty()
                }
                if (code !in 200..299) {
                    SafeLog.w("Wiktionary GitHub API retornou HTTP $code para $urlString")
                    throw IOException("GitHub API returned HTTP $code")
                }

                // Copia a resposta em streaming direto para arquivo temporário em disco e faz parse
                // em streaming sem carregar ~955 assets inteiros como String/DOM na RAM.
                diskCacheFile.parentFile?.mkdirs()
                val tempFile = File(diskCacheFile.parentFile, "${diskCacheFile.name}.tmp")
                try {
                    BufferedInputStream(connection.inputStream, 16 * 1024).use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }

                    val parsed = readWiktionaryEntriesFromDiskFile(tempFile, displayLocale).orEmpty()
                    if (parsed.isNotEmpty()) {
                        if (diskCacheFile.exists()) {
                            diskCacheFile.delete()
                        }
                        if (!tempFile.renameTo(diskCacheFile)) {
                            tempFile.copyTo(diskCacheFile, overwrite = true)
                            tempFile.delete()
                        }
                        val responseEtag = connection.getHeaderField("ETag")?.trim()
                        if (!responseEtag.isNullOrEmpty()) {
                            runCatching { etagFile.writeText(responseEtag, StandardCharsets.UTF_8) }
                        }
                    } else {
                        tempFile.delete()
                    }
                    parsed
                } catch (e: Throwable) {
                    runCatching { tempFile.delete() }
                    throw e
                }
            } finally {
                connection.disconnect()
            }
        }

        private fun readWiktionaryEntriesFromDiskFile(
            file: File,
            displayLocale: Locale
        ): List<CatalogDictionary>? = runCatching {
            InputStreamReader(BufferedInputStream(FileInputStream(file), 16 * 1024), StandardCharsets.UTF_8).use { reader ->
                parseWiktionaryReleaseJsonStream(reader, displayLocale)
            }
        }.onFailure { ex ->
            SafeLog.w("Falha ao ler/parsear cache Wiktionary em ${file.name}: ${ex.message}", ex)
        }.getOrNull()

        /**
         * Constrói a lista curada de fallback direto do Wiktionary (`releases/latest/download/{pair}.tar.zst`),
         * imune ao rate limit da API REST do GitHub.
         */
        fun buildWiktionaryFallbackEntries(
            displayLocale: Locale = Locale.ENGLISH
        ): List<CatalogDictionary> = WIKTIONARY_FALLBACK_PAIRS.mapNotNull { pair ->
            val parts = pair.split('-', limit = 2)
            if (parts.size != 2) return@mapNotNull null
            buildWiktionaryCatalogEntry(
                sourceCode = parts[0].lowercase(Locale.ROOT),
                targetCode = parts[1].lowercase(Locale.ROOT),
                downloadUrl = "$WIKTIONARY_DIRECT_DOWNLOAD_PREFIX$pair.tar.zst",
                sizeBytes = null,
                tagName = null,
                displayLocale = displayLocale
            )
        }

        /**
         * Faz parse da resposta JSON de `releases/latest` do repositório `xxyzz/wiktionary_stardict`,
         * extraindo todos os assets `.tar.zst` (bilíngues como `en-pt.tar.zst` e monolíngues como
         * `de-de.tar.zst`) usando leitura em streaming.
         */
        fun parseWiktionaryReleaseJson(
            jsonText: String,
            displayLocale: Locale = Locale.ENGLISH
        ): List<CatalogDictionary> = parseWiktionaryReleaseJsonStream(
            reader = StringReader(jsonText),
            displayLocale = displayLocale
        )

        /**
         * Parser em streaming (baixo uso de memória) focado exclusivamente nos campos `tag_name` e
         * `assets[].{name, size, browser_download_url}` do JSON de releases do GitHub (~955 assets).
         */
        fun parseWiktionaryReleaseJsonStream(
            reader: Reader,
            displayLocale: Locale = Locale.ENGLISH
        ): List<CatalogDictionary> {
            val scanner = StreamingJsonScanner(BufferedReader(reader, 16 * 1024))
            var tagName: String? = null
            val rawAssets = ArrayList<RawWiktionaryAsset>()

            if (!scanner.tryConsume('{')) return emptyList()
            while (true) {
                scanner.skipWhitespace()
                if (scanner.tryConsume('}')) break
                val key = scanner.readString()
                scanner.expect(':')
                when (key) {
                    "tag_name" -> {
                        tagName = scanner.readNullableString()?.trim()?.takeIf { it.isNotEmpty() }
                    }
                    "assets" -> {
                        if (scanner.tryConsume('[')) {
                            while (true) {
                                scanner.skipWhitespace()
                                if (scanner.tryConsume(']')) break
                                readSingleAssetObject(scanner)?.let { rawAssets.add(it) }
                                scanner.skipWhitespace()
                                if (!scanner.tryConsume(',')) {
                                    scanner.expect(']')
                                    break
                                }
                            }
                        } else {
                            scanner.skipValue()
                        }
                    }
                    else -> scanner.skipValue()
                }
                scanner.skipWhitespace()
                if (!scanner.tryConsume(',')) {
                    scanner.expect('}')
                    break
                }
            }

            val result = ArrayList<CatalogDictionary>(rawAssets.size)
            val seenIds = HashSet<String>()
            for (asset in rawAssets) {
                val match = WIKTIONARY_ASSET_REGEX.matchEntire(asset.name) ?: continue
                val url = asset.downloadUrl
                if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
                    continue
                }
                val sourceCode = match.groupValues[1].lowercase(Locale.ROOT)
                val targetCode = match.groupValues[2].lowercase(Locale.ROOT)
                val id = "wiktionary_${sourceCode}_${targetCode}"
                if (!seenIds.add(id)) continue

                result.add(
                    buildWiktionaryCatalogEntry(
                        sourceCode = sourceCode,
                        targetCode = targetCode,
                        downloadUrl = url,
                        sizeBytes = asset.sizeBytes,
                        tagName = tagName,
                        displayLocale = displayLocale
                    )
                )
            }
            return result
        }

        private fun readSingleAssetObject(scanner: StreamingJsonScanner): RawWiktionaryAsset? {
            if (!scanner.tryConsume('{')) {
                scanner.skipValue()
                return null
            }
            var name: String? = null
            var sizeBytes: Long? = null
            var downloadUrl: String? = null

            while (true) {
                scanner.skipWhitespace()
                if (scanner.tryConsume('}')) break
                val key = scanner.readString()
                scanner.expect(':')
                when (key) {
                    "name" -> name = scanner.readNullableString()?.trim()
                    "browser_download_url" -> downloadUrl = scanner.readNullableString()?.trim()
                    "size" -> sizeBytes = scanner.readNullableLong()?.takeIf { it > 0L }
                    else -> scanner.skipValue()
                }
                scanner.skipWhitespace()
                if (!scanner.tryConsume(',')) {
                    scanner.expect('}')
                    break
                }
            }

            val validName = name?.takeIf { it.isNotEmpty() } ?: return null
            val validUrl = downloadUrl?.takeIf { it.isNotEmpty() } ?: return null
            return RawWiktionaryAsset(name = validName, sizeBytes = sizeBytes, downloadUrl = validUrl)
        }

        private fun buildWiktionaryCatalogEntry(
            sourceCode: String,
            targetCode: String,
            downloadUrl: String,
            sizeBytes: Long?,
            tagName: String?,
            displayLocale: Locale
        ): CatalogDictionary {
            val id = "wiktionary_${sourceCode}_${targetCode}"
            val isBilingual = !sourceCode.equals(targetCode, ignoreCase = true)
            val sourceName = FreeDictLanguageNames.resolveDisplayName(sourceCode, displayLocale)
            val targetName = FreeDictLanguageNames.resolveDisplayName(targetCode, displayLocale)
            val title = if (isBilingual) "$sourceName → $targetName" else sourceName

            val iso1Pair = "${FreeDictLanguageNames.normalizeToIso1(sourceCode)}-${FreeDictLanguageNames.normalizeToIso1(targetCode)}"
            val popularRank = POPULAR_ISO1_RANK[iso1Pair] ?: Int.MAX_VALUE
            val isPopular = popularRank != Int.MAX_VALUE

            val searchText = buildString {
                append(sourceCode).append('-').append(targetCode).append(' ')
                append(iso1Pair).append(' ')
                append(title.lowercase(Locale.ROOT)).append(' ')
                append(FreeDictLanguageNames.buildSearchAliases(sourceCode, displayLocale)).append(' ')
                if (isBilingual) {
                    append(FreeDictLanguageNames.buildSearchAliases(targetCode, displayLocale)).append(' ')
                }
                append("wiktionary cc by-sa 4.0")
            }

            return CatalogDictionary(
                id = id,
                title = title,
                sourceLang = sourceCode,
                targetLang = targetCode,
                isBilingual = isBilingual,
                sourceName = CatalogSource.WIKTIONARY.displayName,
                source = CatalogSource.WIKTIONARY,
                entryCount = null,
                sizeBytes = sizeBytes,
                license = "CC BY-SA 4.0",
                downloadUrl = downloadUrl,
                version = tagName,
                isPopular = isPopular,
                popularRank = popularRank,
                searchText = searchText
            )
        }

        fun buildReaderDictCuratedEntries(
            displayLocale: Locale = Locale.ENGLISH
        ): List<CatalogDictionary> = CURATED_READER_DICT_LANGS.map { lang ->
            val langName = FreeDictLanguageNames.resolveDisplayName(lang, displayLocale)
            val pairKey = "$lang-$lang"
            val popularRank = POPULAR_ISO1_RANK[pairKey] ?: Int.MAX_VALUE
            val searchText = buildString {
                append(lang).append(' ')
                append(pairKey).append(' ')
                append(langName.lowercase(Locale.ROOT)).append(' ')
                append(FreeDictLanguageNames.buildSearchAliases(lang, displayLocale)).append(' ')
                append("reader.dict readerdict monolingual cc by-sa mit")
            }
            CatalogDictionary(
                id = "readerdict_${lang}_${lang}",
                title = langName,
                sourceLang = lang,
                targetLang = lang,
                isBilingual = false,
                sourceName = CatalogSource.READER_DICT.displayName,
                source = CatalogSource.READER_DICT,
                entryCount = null,
                sizeBytes = null,
                license = "CC BY-SA / MIT",
                downloadUrl = "https://www.reader-dict.com/file/$lang/dict-$lang-$lang.zip",
                version = null,
                isPopular = true,
                popularRank = popularRank,
                searchText = searchText
            )
        }

        fun archiveFileNameFor(entry: CatalogDictionary): String {
            val urlPath = runCatching { URL(entry.downloadUrl).path }.getOrDefault(entry.downloadUrl)
            val rawName = urlPath.substringAfterLast('/').trim()
            val lower = rawName.lowercase(Locale.ROOT)
            return when {
                lower.endsWith(".tar.zst") ||
                    lower.endsWith(".tzst") ||
                    lower.endsWith(".tar.xz") ||
                    lower.endsWith(".txz") ||
                    lower.endsWith(".tar.bz2") ||
                    lower.endsWith(".tbz2") ||
                    lower.endsWith(".tar.gz") ||
                    lower.endsWith(".tgz") ||
                    lower.endsWith(".zip") -> rawName
                else -> "${entry.id}.tar.zst"
            }
        }

        private fun FreeDictCatalogEntry.toCatalogDictionary(): CatalogDictionary {
            val iso1Pair = "${FreeDictLanguageNames.normalizeToIso1(sourceCode)}-${FreeDictLanguageNames.normalizeToIso1(targetCode)}"
            val unifiedRank = POPULAR_ISO1_RANK[iso1Pair] ?: popularRank
            val isBilingual = !sourceCode.equals(targetCode, ignoreCase = true)
            return CatalogDictionary(
                id = dictionaryCode,
                title = displayTitle,
                sourceLang = sourceCode,
                targetLang = targetCode,
                isBilingual = isBilingual,
                sourceName = CatalogSource.FREEDICT.displayName,
                source = CatalogSource.FREEDICT,
                entryCount = headwords.takeIf { it > 0 },
                sizeBytes = sizeBytes.takeIf { it > 0L },
                license = license,
                downloadUrl = downloadUrl,
                version = version,
                isPopular = isPopular || unifiedRank != Int.MAX_VALUE,
                popularRank = unifiedRank,
                searchText = "$searchText freedict"
            )
        }
    }

    private data class RawWiktionaryAsset(
        val name: String,
        val sizeBytes: Long?,
        val downloadUrl: String
    )

    /**
     * Scanner JSON em streaming sobre [Reader] com buffer de 1 caractere: permite percorrer JSONs
     * grandes do GitHub (~955 assets) pulando campos irrelevantes sem materializar árvores na RAM.
     */
    private class StreamingJsonScanner(private val reader: Reader) {
        private var lookahead: Int = -2 // -2 = vazio, -1 = EOF

        private fun peekChar(): Int {
            if (lookahead == -2) {
                lookahead = reader.read()
            }
            return lookahead
        }

        private fun nextChar(): Int {
            val ch = peekChar()
            lookahead = -2
            return ch
        }

        fun skipWhitespace() {
            while (true) {
                val ch = peekChar()
                if (ch == -1 || !ch.toChar().isWhitespace()) return
                nextChar()
            }
        }

        fun tryConsume(expected: Char): Boolean {
            skipWhitespace()
            if (peekChar() == expected.code) {
                nextChar()
                return true
            }
            return false
        }

        fun expect(expected: Char) {
            if (!tryConsume(expected)) {
                throw IOException("Expected '$expected' in JSON stream")
            }
        }

        fun readNullableString(): String? {
            skipWhitespace()
            return when (peekChar()) {
                '"'.code -> readString()
                'n'.code -> {
                    consumeLiteral("null")
                    null
                }
                else -> {
                    skipValue()
                    null
                }
            }
        }

        fun readNullableLong(): Long? {
            skipWhitespace()
            val ch = peekChar()
            return when {
                ch == 'n'.code -> {
                    consumeLiteral("null")
                    null
                }
                ch == '"'.code -> readString().trim().toLongOrNull()
                ch == '-'.code || ch in '0'.code..'9'.code -> readNumberToken().toLongOrNull()
                else -> {
                    skipValue()
                    null
                }
            }
        }

        fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                val ch = nextChar()
                if (ch == -1) throw IOException("Unterminated string in JSON stream")
                when (val c = ch.toChar()) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val esc = nextChar()
                        if (esc == -1) throw IOException("Unterminated escape in JSON stream")
                        when (val e = esc.toChar()) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = CharArray(4)
                                for (i in 0 until 4) {
                                    val h = nextChar()
                                    if (h == -1) throw IOException("Incomplete unicode escape")
                                    hex[i] = h.toChar()
                                }
                                val codePoint = String(hex).toIntOrNull(16)
                                    ?: throw IOException("Invalid unicode escape")
                                sb.append(codePoint.toChar())
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun skipValue() {
            skipWhitespace()
            when (val ch = peekChar()) {
                '{'.code -> {
                    nextChar()
                    while (true) {
                        skipWhitespace()
                        if (tryConsume('}')) return
                        readString()
                        expect(':')
                        skipValue()
                        skipWhitespace()
                        if (!tryConsume(',')) {
                            expect('}')
                            return
                        }
                    }
                }
                '['.code -> {
                    nextChar()
                    while (true) {
                        skipWhitespace()
                        if (tryConsume(']')) return
                        skipValue()
                        skipWhitespace()
                        if (!tryConsume(',')) {
                            expect(']')
                            return
                        }
                    }
                }
                '"'.code -> skipString()
                't'.code -> consumeLiteral("true")
                'f'.code -> consumeLiteral("false")
                'n'.code -> consumeLiteral("null")
                '-'.code, in '0'.code..'9'.code -> readNumberToken()
                -1 -> throw IOException("Unexpected EOF in JSON stream")
                else -> throw IOException("Unexpected token '${ch.toChar()}' in JSON stream")
            }
        }

        private fun skipString() {
            expect('"')
            while (true) {
                val ch = nextChar()
                if (ch == -1) throw IOException("Unterminated string in JSON stream")
                if (ch == '"'.code) return
                if (ch == '\\'.code) {
                    val esc = nextChar()
                    if (esc == -1) throw IOException("Unterminated escape in JSON stream")
                    if (esc == 'u'.code) {
                        repeat(4) {
                            if (nextChar() == -1) throw IOException("Incomplete unicode escape")
                        }
                    }
                }
            }
        }

        private fun readNumberToken(): String {
            val sb = StringBuilder()
            while (true) {
                val ch = peekChar()
                if (ch == -1) break
                val c = ch.toChar()
                if (c in '0'..'9' || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    sb.append(c)
                    nextChar()
                } else {
                    break
                }
            }
            return sb.toString()
        }

        private fun consumeLiteral(literal: String) {
            for (expected in literal) {
                val ch = nextChar()
                if (ch != expected.code) {
                    throw IOException("Expected literal '$literal' in JSON stream")
                }
            }
        }
    }
}
