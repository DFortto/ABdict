// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Repositório oficial do catálogo FreeDict (`https://freedict.org/freedict-database.json`).
 *
 * - Usa exclusivamente [HttpURLConnection] sob demanda (sem chamadas em segundo plano).
 * - Mantém cache em memória e em disco (`cacheDir`) para evitar downloads repetidos do índice JSON.
 * - Filtra apenas releases compatíveis com StarDict (`platform == "stardict"`) e prioriza os pares
 *   de idiomas mais procurados no topo da lista.
 */
class FreeDictCatalogRepository(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") },
    private val catalogUrl: String = OFFICIAL_CATALOG_URL,
    private val connectionOpener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val downloader: DictionaryDownloader = DictionaryDownloader(connectionOpener)
) {

    @Volatile
    private var memoryCache: List<FreeDictCatalogEntry>? = null

    @Volatile
    private var memoryCacheLocaleTag: String? = null

    @Volatile
    private var memoryCacheTimestampMs: Long = 0L

    suspend fun fetchCatalog(
        forceRefresh: Boolean = false,
        displayLocale: Locale = Locale.getDefault()
    ): List<FreeDictCatalogEntry> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val localeTag = displayLocale.toLanguageTag()

        if (!forceRefresh) {
            val cachedInMemory = memoryCache
            if (cachedInMemory != null &&
                memoryCacheLocaleTag == localeTag &&
                (now - memoryCacheTimestampMs) < CACHE_TTL_MS
            ) {
                return@withContext cachedInMemory
            }

            val diskCacheFile = catalogCacheFile()
            if (diskCacheFile.isFile && (now - diskCacheFile.lastModified()) < CACHE_TTL_MS) {
                val cachedJson = runCatching {
                    diskCacheFile.readText(StandardCharsets.UTF_8)
                }.getOrNull()
                if (!cachedJson.isNullOrBlank()) {
                    val parsed = runCatching {
                        parseCatalogJson(cachedJson, displayLocale)
                    }.getOrNull()
                    if (!parsed.isNullOrEmpty()) {
                        memoryCache = parsed
                        memoryCacheLocaleTag = localeTag
                        memoryCacheTimestampMs = now
                        return@withContext parsed
                    }
                }
            }
        }

        val freshJson = downloadText(catalogUrl)
        val parsed = parseCatalogJson(freshJson, displayLocale)
        if (parsed.isEmpty()) {
            throw IOException("FreeDict catalog returned no compatible StarDict entries.")
        }

        runCatching {
            val cacheFile = catalogCacheFile()
            cacheFile.parentFile?.mkdirs()
            cacheFile.writeText(freshJson, StandardCharsets.UTF_8)
        }
        memoryCache = parsed
        memoryCacheLocaleTag = localeTag
        memoryCacheTimestampMs = now
        parsed
    }

    /**
     * Faz download em streaming do pacote StarDict (`.tar.zst` / `.tar.xz` / `.tar.bz2` / `.zip`)
     * para [destinationFile] delegando ao [DictionaryDownloader] com suporte a redirecionamentos cross-host.
     */
    suspend fun downloadArchive(
        downloadUrl: String,
        destinationFile: File,
        expectedSizeBytes: Long = 0L,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = downloader.downloadToFile(
        downloadUrl = downloadUrl,
        destinationFile = destinationFile,
        expectedSizeBytes = expectedSizeBytes,
        onProgress = onProgress
    )

    private fun catalogCacheFile(): File = File(cacheRootProvider(), CATALOG_CACHE_FILENAME)

    private suspend fun downloadText(urlString: String): String =
        downloader.downloadText(urlString = urlString)

    companion object {
        const val OFFICIAL_CATALOG_URL = "https://freedict.org/freedict-database.json"
        private const val CATALOG_CACHE_FILENAME = "freedict_catalog_cache.json"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        const val USER_AGENT = DictionaryDownloader.USER_AGENT

        /**
         * Ordem de prioridade dos pares mais falados / procurados exibidos na seção
         * "Popular / Most Spoken Languages".
         */
        val POPULAR_LANGUAGE_PAIRS: List<String> = listOf(
            "eng-por", "por-eng",
            "eng-spa", "spa-eng",
            "eng-fra", "fra-eng",
            "eng-deu", "deu-eng",
            "eng-ita", "ita-eng",
            "eng-rus", "rus-eng",
            "eng-jpn", "eng-ara", "eng-hin",
            "spa-por", "fra-por", "deu-por"
        )

        private val POPULAR_RANK_MAP: Map<String, Int> = POPULAR_LANGUAGE_PAIRS
            .withIndex()
            .associate { (idx, pair) -> pair to idx }

        /**
         * Faz parse do JSON oficial do FreeDict (`freedict-database.json`), filtrando somente
         * entradas que possuem release compatível com `platform == "stardict"` e ordenando os
         * pares populares no topo.
         */
        @Suppress("UNCHECKED_CAST")
        fun parseCatalogJson(
            jsonText: String,
            displayLocale: Locale = Locale.ENGLISH
        ): List<FreeDictCatalogEntry> {
            val root = SimpleJsonParser.parse(jsonText) as? List<*> ?: return emptyList()
            val parsedEntries = ArrayList<FreeDictCatalogEntry>()
            val seenPairs = HashSet<String>()

            for (item in root) {
                val obj = item as? Map<*, *> ?: continue
                val pairCode = (obj["name"] as? String)?.trim()?.lowercase(Locale.ROOT)
                    ?.takeIf { it.contains('-') }
                    ?: continue
                if (!seenPairs.add(pairCode)) continue

                val releases = obj["releases"] as? List<*> ?: continue
                val starDictRelease = selectBestStarDictRelease(releases) ?: continue

                val downloadUrl = extractString(starDictRelease, "URL", "url")
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
                    ?: continue

                val parts = pairCode.split('-', limit = 2)
                if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) continue
                val sourceCode = parts[0]
                val targetCode = parts[1]

                val sourceName = FreeDictLanguageNames.resolveDisplayName(sourceCode, displayLocale)
                val targetName = FreeDictLanguageNames.resolveDisplayName(targetCode, displayLocale)
                val displayTitle = "$sourceName → $targetName"

                val headwords = extractInt(obj, "headwords") ?: 0
                val sizeBytes = extractLong(starDictRelease, "size") ?: 0L
                val version = extractString(starDictRelease, "version")
                    ?: extractString(obj, "edition")
                val license = resolveLicenseLabel(obj)

                val popularRank = POPULAR_RANK_MAP[pairCode] ?: Int.MAX_VALUE
                val isPopular = popularRank != Int.MAX_VALUE

                val searchText = buildString {
                    append(pairCode)
                    append(' ')
                    append(displayTitle.lowercase(Locale.ROOT))
                    append(' ')
                    append(FreeDictLanguageNames.buildSearchAliases(sourceCode, displayLocale))
                    append(' ')
                    append(FreeDictLanguageNames.buildSearchAliases(targetCode, displayLocale))
                    append(' ')
                    append(license.lowercase(Locale.ROOT))
                }

                parsedEntries.add(
                    FreeDictCatalogEntry(
                        pairCode = pairCode,
                        sourceCode = sourceCode,
                        targetCode = targetCode,
                        sourceLanguageName = sourceName,
                        targetLanguageName = targetName,
                        displayTitle = displayTitle,
                        headwords = headwords,
                        license = license,
                        sizeBytes = sizeBytes,
                        downloadUrl = downloadUrl,
                        version = version,
                        isPopular = isPopular,
                        popularRank = popularRank,
                        searchText = searchText
                    )
                )
            }

            return parsedEntries.sortedWith(
                compareBy<FreeDictCatalogEntry>(
                    { it.popularRank },
                    { it.displayTitle.lowercase(Locale.ROOT) },
                    { -it.headwords }
                )
            )
        }

        private fun selectBestStarDictRelease(releases: List<*>): Map<*, *>? {
            val candidates = releases.mapNotNull { it as? Map<*, *> }.filter { rel ->
                val platform = extractString(rel, "platform")
                val url = extractString(rel, "URL", "url")
                platform.equals("stardict", ignoreCase = true) && !url.isNullOrBlank()
            }
            if (candidates.isEmpty()) return null
            return candidates.maxWithOrNull(
                compareBy<Map<*, *>>(
                    { rel ->
                        val url = extractString(rel, "URL", "url").orEmpty().lowercase(Locale.ROOT)
                        when {
                            url.endsWith(".tar.xz") || url.endsWith(".txz") -> 3
                            url.endsWith(".tar.bz2") || url.endsWith(".tbz2") -> 2
                            url.endsWith(".tar.gz") || url.endsWith(".tgz") || url.endsWith(".zip") -> 1
                            else -> 0
                        }
                    },
                    { rel -> extractString(rel, "date").orEmpty() },
                    { rel -> extractString(rel, "version").orEmpty() }
                )
            )
        }

        private fun resolveLicenseLabel(obj: Map<*, *>): String {
            val explicit = extractString(obj, "license", "licence", "copyright")
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
            if (!explicit.isNullOrBlank()) {
                return abbreviateLicense(explicit)
            }
            val sourceUrl = extractString(obj, "sourceURL", "sourceUrl").orEmpty().lowercase(Locale.ROOT)
            val maintainer = extractString(obj, "maintainerName").orEmpty().lowercase(Locale.ROOT)
            return when {
                sourceUrl.contains("wikdict") ||
                    sourceUrl.contains("wiktionary") ||
                    maintainer.contains("wikdict") -> "CC BY-SA 3.0"
                else -> "GPL"
            }
        }

        private fun abbreviateLicense(raw: String): String {
            val lower = raw.lowercase(Locale.ROOT)
            val isGpl = lower.contains("gpl") || lower.contains("general public license")
            return when {
                lower.contains("cc by-sa") ||
                    lower.contains("cc-by-sa") ||
                    (lower.contains("creative commons") && lower.contains("share")) -> "CC BY-SA"
                lower.contains("cc by") || lower.contains("cc-by") -> "CC BY"
                lower.contains("lgpl") || lower.contains("lesser general public") -> "LGPL"
                isGpl && lower.contains("3") -> "GPLv3"
                isGpl && lower.contains("2") -> "GPLv2"
                isGpl -> "GPL"
                lower.contains("fdl") || lower.contains("free documentation") -> "GFDL"
                lower.contains("public domain") -> "Public Domain"
                raw.length > 18 -> raw.take(18).trimEnd()
                else -> raw
            }
        }

        private fun extractString(map: Map<*, *>, vararg keys: String): String? {
            for (key in keys) {
                val value = map[key] as? String
                if (!value.isNullOrBlank()) return value.trim()
            }
            return null
        }

        private fun extractInt(map: Map<*, *>, vararg keys: String): Int? {
            for (key in keys) {
                when (val value = map[key]) {
                    is Number -> return value.toInt()
                    is String -> value.trim().toIntOrNull()?.let { return it }
                }
            }
            return null
        }

        private fun extractLong(map: Map<*, *>, vararg keys: String): Long? {
            for (key in keys) {
                when (val value = map[key]) {
                    is Number -> return value.toLong()
                    is String -> value.trim().toLongOrNull()?.let { return it }
                }
            }
            return null
        }

        fun archiveFileNameFor(entry: FreeDictCatalogEntry): String {
            val urlPath = runCatching { URL(entry.downloadUrl).path }.getOrDefault(entry.downloadUrl)
            val rawName = urlPath.substringAfterLast('/').trim()
            val lower = rawName.lowercase(Locale.ROOT)
            return when {
                lower.endsWith(".tar.xz") ||
                    lower.endsWith(".txz") ||
                    lower.endsWith(".tar.bz2") ||
                    lower.endsWith(".tbz2") ||
                    lower.endsWith(".tar.gz") ||
                    lower.endsWith(".tgz") ||
                    lower.endsWith(".zip") -> rawName
                else -> "freedict-${entry.pairCode}.stardict.tar.xz"
            }
        }
    }
}
