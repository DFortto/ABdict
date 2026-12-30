// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import io.github.dfortto.abdict.data.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Agregador multi-fonte de dicionários gratuitos e open-source em formato StarDict:
 * 1. **Wiktionary StarDict** — carregado exclusivamente do índice oficial `dictionaries.lua` do
 *    KOReader (mantido pelo autor do `wiktionary_stardict`, com URLs `.tar.zst` no Hugging Face),
 *    com cache em disco de 24h e reaproveitamento do último cache salvo em caso de falha de rede.
 *    Nenhuma URL fantasma é montada manualmente.
 * 2. **Open StarDict** — pacotes bilíngues open-source curados e verificados (`.zip` / `.tar.gz`),
 *    cobrindo direções indisponíveis no `dictionaries.lua` e no FreeDict.
 * 3. **reader.dict** (`reader-dict.com`, `.zip`, monolíngues curados)
 * 4. **FreeDict** (`freedict.org/freedict-database.json`, `.tar.xz`, filtrado para >= 5.000 verbetes)
 */
class DictionaryCatalogRepository(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") },
    private val connectionOpener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val downloader: DictionaryDownloader = DictionaryDownloader(connectionOpener),
    private val freeDictRepository: FreeDictCatalogRepository = FreeDictCatalogRepository(
        cacheRootProvider = cacheRootProvider,
        connectionOpener = connectionOpener,
        downloader = downloader
    ),
    private val wiktionaryFetcher: suspend (forceRefresh: Boolean, displayLocale: Locale) -> List<CatalogDictionary> = { force, locale ->
        fetchWiktionaryCatalog(
            cacheRootProvider = cacheRootProvider,
            forceRefresh = force,
            displayLocale = locale,
            downloader = downloader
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
        val curatedBilingualEntries = buildCuratedBilingualEntries(displayLocale)
        val wiktionaryResult = wiktionaryDeferred.await()
        val freeDictResult = freeDictDeferred.await()

        val failedSources = mutableListOf<CatalogSource>()
        // Nunca exibe entradas Wiktionary cuja URL não tenha vindo verificada do índice ou cache local.
        val wiktionaryEntries = wiktionaryResult.getOrElse { error ->
            SafeLog.w("Falha ao carregar catálogo Wiktionary oficial (dictionaries.lua).", error)
            failedSources.add(CatalogSource.WIKTIONARY)
            emptyList()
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

        val wiktionaryBilingualPairs = wiktionaryEntries
            .asSequence()
            .filter { it.isBilingual }
            .map { "${it.normalizedSourceIso1}-${it.normalizedTargetIso1}" }
            .toHashSet()
        val deduplicatedCuratedBilinguals = curatedBilingualEntries.filterNot { entry ->
            "${entry.normalizedSourceIso1}-${entry.normalizedTargetIso1}" in wiktionaryBilingualPairs
        }

        val combined = ArrayList<CatalogDictionary>(
            wiktionaryEntries.size + deduplicatedCuratedBilinguals.size + readerDictEntries.size + freeDictEntries.size
        ).apply {
            addAll(wiktionaryEntries)
            addAll(deduplicatedCuratedBilinguals)
            addAll(readerDictEntries)
            addAll(freeDictEntries)
        }.distinctBy { it.id }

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
    ): File = downloader.downloadToFile(
        downloadUrl = downloadUrl,
        destinationFile = destinationFile,
        expectedSizeBytes = expectedSizeBytes,
        onProgress = onProgress
    )

    companion object {
        const val WIKTIONARY_CATALOG_URL =
            "https://raw.githubusercontent.com/koreader/koreader/master/frontend/ui/data/dictionaries.lua"
        const val WIKTIONARY_CACHE_FILENAME = "wiktionary_dictionaries_lua_cache.lua"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000
        const val USER_AGENT = DictionaryDownloader.USER_AGENT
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
            "en-bn", "bn-en",
            "en-tr", "tr-en",
            "en-uk", "uk-en",
            "en-fa", "fa-en",
            "es-pt", "pt-es",
            "fr-pt", "pt-fr",
            "de-pt", "pt-de",
            // Monolíngues mais buscados
            "pt-pt", "en-en", "es-es", "fr-fr", "de-de", "it-it", "ru-ru", "el-el", "sv-sv", "ca-ca"
        )

        internal val POPULAR_ISO1_RANK: Map<String, Int> = POPULAR_ISO1_PAIRS
            .withIndex()
            .associate { (idx, pair) -> pair to idx }

        /**
         * Lista curada de dicionários monolíngues gratuitos do projeto open-source reader.dict.
         */
        val CURATED_READER_DICT_LANGS: List<String> = listOf(
            "pt", "en", "es", "fr", "de", "it", "ru", "el", "sv", "ca"
        )

        internal data class CuratedBilingualSpec(
            val id: String,
            val sourceLang: String,
            val targetLang: String,
            val entryCount: Int,
            val sizeBytes: Long,
            val license: String,
            val downloadUrl: String,
            val extraSearchTerms: String = ""
        )

        /**
         * Pacotes StarDict bilíngues open-source verificados (HTTP 200 e estrutura `.ifo`/`.idx`/`.dict`
         * validada) para pares de idiomas que não possuem pacote `.tar.zst` no `dictionaries.lua`
         * do KOReader nem entrada no FreeDict.
         */
        internal val CURATED_BILINGUAL_SPECS: List<CuratedBilingualSpec> = listOf(
            CuratedBilingualSpec(
                id = "openstardict_en_bn",
                sourceLang = "en",
                targetLang = "bn",
                entryCount = 93_421,
                sizeBytes = 1_200_894L,
                license = "MIT",
                downloadUrl = "https://github.com/bijitchakraborty/en-bn-dictionary-koreader/releases/download/v1.0.0/En-Bn.zip",
                extraSearchTerms = "en-bn eng-ben bengali bangla"
            ),
            CuratedBilingualSpec(
                id = "openstardict_en_uk",
                sourceLang = "en",
                targetLang = "uk",
                entryCount = 78_703,
                sizeBytes = 5_750_227L,
                license = "AGPL-3.0",
                downloadUrl = "https://github.com/bakustarver/ukr-dictionaries-list-opensource/releases/download/en-ua_angloukrayinskii_slovnik_miballa_engukr/Stardict-en-ua_angloukrayinskii_slovnik_miballa_engukr.zip",
                extraSearchTerms = "en-uk en-ua eng-ukr ukrainian"
            ),
            CuratedBilingualSpec(
                id = "openstardict_en_fa",
                sourceLang = "en",
                targetLang = "fa",
                entryCount = 145_072,
                sizeBytes = 4_512_454L,
                license = "MIT",
                downloadUrl = "https://github.com/hossein1376/English-Persian-Kindle-Custom-Dictionary/raw/main/English%20Persian%20Dictionary.tar.gz",
                extraSearchTerms = "en-fa en-prs eng-fas eng-prs fa-af dari persian farsi"
            ),
            CuratedBilingualSpec(
                id = "openstardict_wo_en",
                sourceLang = "wo",
                targetLang = "en",
                entryCount = 614,
                sizeBytes = 13_869L,
                license = "CC BY-SA 3.0",
                downloadUrl = "https://raw.githubusercontent.com/Vuizur/Wiktionary-Dictionaries/master/Wolof-English%20Wiktionary%20dictionary%20stardict.tar.gz",
                extraSearchTerms = "wo-en wol-eng wolof wiktionary"
            ),
            CuratedBilingualSpec(
                id = "openstardict_bm_en",
                sourceLang = "bm",
                targetLang = "en",
                entryCount = 650,
                sizeBytes = 15_256L,
                license = "CC BY-SA 3.0",
                downloadUrl = "https://raw.githubusercontent.com/Vuizur/Wiktionary-Dictionaries/master/Bambara-English%20Wiktionary%20dictionary%20stardict.tar.gz",
                extraSearchTerms = "bm-en bam-eng bambara bamanankan wiktionary"
            )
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
            downloader: DictionaryDownloader = DictionaryDownloader()
        ): List<CatalogDictionary> = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val localeTag = displayLocale.toLanguageTag()
            val diskFile = File(cacheRootProvider(), WIKTIONARY_CACHE_FILENAME)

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

            var lastError: Throwable? = null
            try {
                val luaText = downloader.downloadText(
                    urlString = WIKTIONARY_CATALOG_URL,
                    connectTimeoutMs = CONNECT_TIMEOUT_MS,
                    readTimeoutMs = READ_TIMEOUT_MS,
                    acceptHeader = "text/plain, */*"
                )
                val parsed = parseWiktionaryLuaCatalog(luaText, displayLocale)
                if (parsed.isNotEmpty()) {
                    writeCacheAtomically(diskFile, luaText)
                    wiktionaryMemoryCache = parsed
                    wiktionaryCacheLocaleTag = localeTag
                    wiktionaryCacheTimestampMs = now
                    return@withContext parsed
                }
                lastError = IOException("KOReader dictionaries.lua returned no verified wiktionary_stardict .tar.zst entries.")
                SafeLog.w(lastError.message.orEmpty())
            } catch (throwable: Throwable) {
                if (throwable is CancellationException) throw throwable
                lastError = throwable
                SafeLog.w(
                    "Falha ao baixar índice Wiktionary em $WIKTIONARY_CATALOG_URL (${throwable.javaClass.simpleName}: ${throwable.message}); " +
                        "tentando reutilizar o último cache local salvo.",
                    throwable
                )
            }

            // Em caso de falha de rede, reutiliza o último cache salvo (mesmo expirado).
            if (diskFile.isFile) {
                val staleDiskEntries = readWiktionaryEntriesFromDiskFile(diskFile, displayLocale)
                if (!staleDiskEntries.isNullOrEmpty()) {
                    wiktionaryMemoryCache = staleDiskEntries
                    wiktionaryCacheLocaleTag = localeTag
                    wiktionaryCacheTimestampMs = now
                    return@withContext staleDiskEntries
                }
            }

            // Sem índice online nem cache local: não inventa links 404 fantasma.
            throw lastError ?: IOException("Unable to load Wiktionary catalog from $WIKTIONARY_CATALOG_URL")
        }

        fun parseWiktionaryLuaCatalog(
            luaContent: String,
            displayLocale: Locale = Locale.ENGLISH
        ): List<CatalogDictionary> = WiktionaryCatalogParser.parseToCatalogDictionaries(
            luaContent = luaContent,
            displayLocale = displayLocale,
            popularRankMap = POPULAR_ISO1_RANK
        )

        private fun readWiktionaryEntriesFromDiskFile(
            file: File,
            displayLocale: Locale
        ): List<CatalogDictionary>? = runCatching {
            val content = file.readText(StandardCharsets.UTF_8)
            parseWiktionaryLuaCatalog(content, displayLocale)
        }.onFailure { ex ->
            SafeLog.w("Falha ao ler/parsear cache Wiktionary em ${file.name}: ${ex.message}", ex)
        }.getOrNull()

        private fun writeCacheAtomically(diskFile: File, content: String) {
            runCatching {
                diskFile.parentFile?.mkdirs()
                val tmp = File(diskFile.parentFile, "${diskFile.name}.tmp")
                tmp.writeText(content, StandardCharsets.UTF_8)
                if (diskFile.exists()) {
                    diskFile.delete()
                }
                if (!tmp.renameTo(diskFile)) {
                    tmp.copyTo(diskFile, overwrite = true)
                    tmp.delete()
                }
            }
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

        fun buildCuratedBilingualEntries(
            displayLocale: Locale = Locale.ENGLISH
        ): List<CatalogDictionary> = CURATED_BILINGUAL_SPECS.map { spec ->
            val sourceIso1 = FreeDictLanguageNames.normalizeToIso1(spec.sourceLang)
            val targetIso1 = FreeDictLanguageNames.normalizeToIso1(spec.targetLang)
            val sourceDisplay = FreeDictLanguageNames.formatCatalogLanguageLabel(spec.sourceLang, displayLocale)
            val targetDisplay = FreeDictLanguageNames.formatCatalogLanguageLabel(spec.targetLang, displayLocale)
            val title = "$sourceDisplay → $targetDisplay"
            val pairKey = "$sourceIso1-$targetIso1"
            val popularRank = POPULAR_ISO1_RANK[pairKey] ?: Int.MAX_VALUE
            val searchText = buildString {
                append(pairKey).append(' ')
                append(title.lowercase(Locale.ROOT)).append(' ')
                append(FreeDictLanguageNames.buildSearchAliases(spec.sourceLang, displayLocale)).append(' ')
                append(FreeDictLanguageNames.buildSearchAliases(spec.targetLang, displayLocale)).append(' ')
                if (spec.extraSearchTerms.isNotBlank()) {
                    append(spec.extraSearchTerms.lowercase(Locale.ROOT)).append(' ')
                }
                append("open stardict bilingual ").append(spec.license.lowercase(Locale.ROOT))
            }
            CatalogDictionary(
                id = spec.id,
                title = title,
                sourceLang = sourceIso1,
                targetLang = targetIso1,
                isBilingual = true,
                sourceName = CatalogSource.OPEN_STARDICT.displayName,
                source = CatalogSource.OPEN_STARDICT,
                entryCount = spec.entryCount,
                sizeBytes = spec.sizeBytes,
                license = spec.license,
                downloadUrl = spec.downloadUrl,
                version = null,
                isPopular = popularRank != Int.MAX_VALUE,
                popularRank = popularRank,
                searchText = searchText
            )
        }

        fun archiveFileNameFor(entry: CatalogDictionary): String {
            val cleanPath = runCatching { URL(entry.downloadUrl).path }
                .getOrDefault(WiktionaryCatalogParser.stripUrlQueryAndFragment(entry.downloadUrl))
                .let { WiktionaryCatalogParser.stripUrlQueryAndFragment(it) }
            val rawName = cleanPath.substringAfterLast('/').trim().replace("%20", "_")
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
