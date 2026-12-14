// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * Agregador multi-fonte de dicionários gratuitos e open-source em formato StarDict:
 * 1. **Wiktionary StarDict** (`xxyzz/wiktionary_stardict`, `.tar.zst`, bilíngues e monolíngues completos)
 * 2. **reader.dict** (`reader-dict.com`, `.zip`, monolíngues curados)
 * 3. **FreeDict** (`freedict.org/freedict-database.json`, `.tar.xz`, filtrado para >= 5.000 verbetes)
 *
 * Resiliente a falhas parciais: se uma fonte remota falhar (ex.: rate limit do GitHub), as demais
 * fontes carregam normalmente sem quebrar a tela.
 */
class DictionaryCatalogRepository(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") },
    private val freeDictRepository: FreeDictCatalogRepository = FreeDictCatalogRepository(cacheRootProvider),
    private val wiktionaryFetcher: suspend (forceRefresh: Boolean, displayLocale: Locale) -> List<CatalogDictionary> = { force, locale ->
        fetchWiktionaryCatalog(cacheRootProvider, force, locale)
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
        val wiktionaryEntries = wiktionaryResult.getOrElse {
            failedSources.add(CatalogSource.WIKTIONARY)
            emptyList()
        }
        val freeDictEntries = freeDictResult.getOrElse {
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
        private const val WIKTIONARY_CACHE_FILENAME = "wiktionary_stardict_release_cache.json"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val USER_AGENT = "ABdict/Android (Open Dictionary Catalog)"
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
            "en-ja", "en-ar", "en-hi",
            "es-pt", "fr-pt", "de-pt",
            // Monolíngues mais buscados
            "pt-pt", "en-en", "es-es", "fr-fr", "de-de", "it-it", "ru-ru", "el-el", "sv-sv", "ca-ca"
        )

        private val POPULAR_ISO1_RANK: Map<String, Int> = POPULAR_ISO1_PAIRS
            .withIndex()
            .associate { (idx, pair) -> pair to idx }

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

        internal suspend fun fetchWiktionaryCatalog(
            cacheRootProvider: () -> File,
            forceRefresh: Boolean,
            displayLocale: Locale
        ): List<CatalogDictionary> = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val localeTag = displayLocale.toLanguageTag()

            if (!forceRefresh) {
                val cachedMem = wiktionaryMemoryCache
                if (cachedMem != null &&
                    wiktionaryCacheLocaleTag == localeTag &&
                    (now - wiktionaryCacheTimestampMs) < CACHE_TTL_MS
                ) {
                    return@withContext cachedMem
                }

                val diskFile = File(cacheRootProvider(), WIKTIONARY_CACHE_FILENAME)
                if (diskFile.isFile && (now - diskFile.lastModified()) < CACHE_TTL_MS) {
                    val cachedJson = runCatching {
                        diskFile.readText(StandardCharsets.UTF_8)
                    }.getOrNull()
                    if (!cachedJson.isNullOrBlank()) {
                        val parsed = runCatching {
                            parseWiktionaryReleaseJson(cachedJson, displayLocale)
                        }.getOrNull()
                        if (!parsed.isNullOrEmpty()) {
                            wiktionaryMemoryCache = parsed
                            wiktionaryCacheLocaleTag = localeTag
                            wiktionaryCacheTimestampMs = now
                            return@withContext parsed
                        }
                    }
                }
            }

            val freshJson = downloadGitHubReleaseJson(WIKTIONARY_LATEST_RELEASE_URL)
            val parsed = parseWiktionaryReleaseJson(freshJson, displayLocale)
            if (parsed.isEmpty()) {
                throw IOException("GitHub release for xxyzz/wiktionary_stardict returned no StarDict assets.")
            }

            runCatching {
                val cacheFile = File(cacheRootProvider(), WIKTIONARY_CACHE_FILENAME)
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeText(freshJson, StandardCharsets.UTF_8)
            }
            wiktionaryMemoryCache = parsed
            wiktionaryCacheLocaleTag = localeTag
            wiktionaryCacheTimestampMs = now
            parsed
        }

        private suspend fun downloadGitHubReleaseJson(urlString: String): String {
            coroutineContext.ensureActive()
            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            return try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IOException("GitHub API returned HTTP $code")
                }
                connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

        /**
         * Faz parse da resposta JSON de `releases/latest` do repositório `xxyzz/wiktionary_stardict`,
         * extraindo todos os assets `.tar.zst` (bilíngues como `en-pt.tar.zst` e monolíngues como
         * `de-de.tar.zst`).
         */
        fun parseWiktionaryReleaseJson(
            jsonText: String,
            displayLocale: Locale = Locale.ENGLISH
        ): List<CatalogDictionary> {
            val root = SimpleJsonParser.parse(jsonText) as? Map<*, *> ?: return emptyList()
            val tagName = (root["tag_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val assets = root["assets"] as? List<*> ?: return emptyList()

            val result = ArrayList<CatalogDictionary>()
            val seenIds = HashSet<String>()

            for (rawAsset in assets) {
                val asset = rawAsset as? Map<*, *> ?: continue
                val assetName = (asset["name"] as? String)?.trim() ?: continue
                val match = WIKTIONARY_ASSET_REGEX.matchEntire(assetName) ?: continue

                val downloadUrl = (asset["browser_download_url"] as? String)?.trim()
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
                    ?: continue

                val sourceCode = match.groupValues[1].lowercase(Locale.ROOT)
                val targetCode = match.groupValues[2].lowercase(Locale.ROOT)
                val id = "wiktionary_${sourceCode}_${targetCode}"
                if (!seenIds.add(id)) continue

                val isBilingual = !sourceCode.equals(targetCode, ignoreCase = true)
                val sourceName = FreeDictLanguageNames.resolveDisplayName(sourceCode, displayLocale)
                val targetName = FreeDictLanguageNames.resolveDisplayName(targetCode, displayLocale)
                val title = if (isBilingual) "$sourceName → $targetName" else sourceName

                val sizeBytes = when (val rawSize = asset["size"]) {
                    is Number -> rawSize.toLong().takeIf { it > 0L }
                    is String -> rawSize.trim().toLongOrNull()?.takeIf { it > 0L }
                    else -> null
                }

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

                result.add(
                    CatalogDictionary(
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
                )
            }

            return result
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
}
