// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import java.util.Locale

enum class CatalogSource(val displayName: String) {
    WIKTIONARY("Wiktionary"),
    READER_DICT("reader.dict"),
    OPEN_STARDICT("Open StarDict"),
    FREEDICT("FreeDict")
}

enum class CatalogFilter {
    POPULAR,
    BILINGUAL,
    MONOLINGUAL,
    ALL
}

/**
 * Modelo unificado para todas as fontes open-source do catálogo integrado
 * (Wiktionary StarDict, reader.dict e FreeDict).
 */
data class CatalogDictionary(
    val id: String,
    val title: String,
    val sourceLang: String,
    val targetLang: String,
    val isBilingual: Boolean,
    val sourceName: String,
    val source: CatalogSource,
    val entryCount: Int?,
    val sizeBytes: Long?,
    val license: String,
    val downloadUrl: String,
    val version: String? = null,
    val isPopular: Boolean = false,
    val popularRank: Int = Int.MAX_VALUE,
    val searchText: String = ""
) {
    val normalizedSourceIso1: String
        get() = FreeDictLanguageNames.normalizeToIso1(sourceLang)

    val normalizedTargetIso1: String
        get() = FreeDictLanguageNames.normalizeToIso1(targetLang)

    val isLargeDownload: Boolean
        get() = (sizeBytes ?: 0L) >= LARGE_DOWNLOAD_THRESHOLD_BYTES

    fun formattedSizeMb(): String? {
        val bytes = sizeBytes ?: return null
        if (bytes <= 0L) return null
        val mb = bytes.toDouble() / BYTES_PER_MEGABYTE
        return when {
            mb < 0.1 -> "0.1"
            mb >= 100.0 -> String.format(Locale.US, "%.0f", mb)
            else -> String.format(Locale.US, "%.1f", mb)
        }
    }

    fun matchesInstalled(installedDictionaries: List<DictionaryEntity>): Boolean {
        val idLower = id.lowercase(Locale.ROOT)
        return installedDictionaries.any { dict ->
            val codeLower = dict.code.lowercase(Locale.ROOT)
            codeLower == idLower ||
                codeLower.startsWith("${idLower}_") ||
                (
                    source == CatalogSource.FREEDICT &&
                        codeLower.contains("freedict") &&
                        FreeDictLanguageNames.normalizeToIso1(dict.sourceLanguage) == normalizedSourceIso1 &&
                        FreeDictLanguageNames.normalizeToIso1(dict.targetLanguage) == normalizedTargetIso1
                    )
        }
    }

    companion object {
        private const val BYTES_PER_MEGABYTE = 1024.0 * 1024.0
        const val LARGE_DOWNLOAD_THRESHOLD_BYTES = 30L * 1024L * 1024L
    }
}

data class CatalogFetchResult(
    val entries: List<CatalogDictionary>,
    val failedSources: List<CatalogSource> = emptyList()
)

data class CatalogDownloadState(
    val dictionaryId: String,
    val title: String,
    val phase: FreeDictDownloadPhase,
    val progressFraction: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val indexedEntries: Int = 0
)

data class DictionaryCatalogUiState(
    val isLoading: Boolean = false,
    val entries: List<CatalogDictionary> = emptyList(),
    val searchQuery: String = "",
    val errorMessage: String? = null,
    val failedSources: List<CatalogSource> = emptyList(),
    val activeDownload: CatalogDownloadState? = null,
    val queuedIds: Set<String> = emptySet()
) {
    val filteredEntries: List<CatalogDictionary>
        get() {
            val tokens = searchQuery
                .trim()
                .lowercase(Locale.ROOT)
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return entries
            return entries.filter { entry ->
                tokens.all { token -> entry.searchText.contains(token) }
            }
        }
}

/**
 * Ordena e filtra o catálogo unificado para a aba Dictionaries e o Onboarding:
 * 1. Aplica o chip de filtro ativo (`Popular`, `Bilingual`, `Monolingual`, `All`).
 * 2. Prioriza no topo os dicionários mais completos (`Wiktionary` e `reader.dict`) compatíveis
 *    com o idioma do dispositivo (`Locale.getDefault()`), seguidos pelos idiomas mais falados
 *    e pelo FreeDict complementar.
 */
fun sortAndFilterCatalog(
    entries: List<CatalogDictionary>,
    locale: Locale = Locale.getDefault(),
    filter: CatalogFilter = CatalogFilter.ALL
): List<CatalogDictionary> {
    val systemIso1 = FreeDictLanguageNames.normalizeToIso1(locale.language)
    val shouldBoostSystemLanguage = systemIso1.isNotBlank() && systemIso1 != "en"

    val filtered = when (filter) {
        CatalogFilter.ALL -> entries
        CatalogFilter.BILINGUAL -> entries.filter { it.isBilingual }
        CatalogFilter.MONOLINGUAL -> entries.filter { !it.isBilingual }
        CatalogFilter.POPULAR -> entries.filter { entry ->
            entry.isPopular || (
                shouldBoostSystemLanguage &&
                    (entry.normalizedSourceIso1 == systemIso1 || entry.normalizedTargetIso1 == systemIso1)
                )
        }
    }

    fun sourceQualityRank(source: CatalogSource): Int = when (source) {
        CatalogSource.WIKTIONARY -> 0
        CatalogSource.READER_DICT -> 1
        CatalogSource.OPEN_STARDICT -> 1
        CatalogSource.FREEDICT -> 2
    }

    fun priorityTier(entry: CatalogDictionary): Int {
        val isCompleteSource = entry.source == CatalogSource.WIKTIONARY ||
            entry.source == CatalogSource.READER_DICT ||
            entry.source == CatalogSource.OPEN_STARDICT
        val matchesSystem = shouldBoostSystemLanguage &&
            (entry.normalizedSourceIso1 == systemIso1 || entry.normalizedTargetIso1 == systemIso1)
        val isEnToSystem = shouldBoostSystemLanguage &&
            entry.normalizedSourceIso1 == "en" && entry.normalizedTargetIso1 == systemIso1
        val isSystemToEn = shouldBoostSystemLanguage &&
            entry.normalizedSourceIso1 == systemIso1 && entry.normalizedTargetIso1 == "en"
        val isSystemMono = shouldBoostSystemLanguage &&
            !entry.isBilingual && entry.normalizedSourceIso1 == systemIso1

        return when {
            isCompleteSource && isEnToSystem -> 0
            isCompleteSource && isSystemToEn -> 1
            isCompleteSource && isSystemMono -> 2
            isCompleteSource && matchesSystem -> 3
            isCompleteSource && entry.isPopular -> 4
            !isCompleteSource && matchesSystem -> 5
            !isCompleteSource && entry.isPopular -> 6
            isCompleteSource -> 7
            else -> 8
        }
    }

    return filtered.sortedWith(
        compareBy<CatalogDictionary>(
            { priorityTier(it) },
            { it.popularRank },
            { sourceQualityRank(it.source) },
            { it.title.lowercase(Locale.ROOT) },
            { -(it.entryCount ?: 0) }
        )
    )
}
