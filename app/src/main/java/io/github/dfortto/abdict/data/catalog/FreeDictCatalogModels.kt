// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import java.util.Locale

data class FreeDictCatalogEntry(
    val pairCode: String,
    val sourceCode: String,
    val targetCode: String,
    val sourceLanguageName: String,
    val targetLanguageName: String,
    val displayTitle: String,
    val headwords: Int,
    val license: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val version: String?,
    val isPopular: Boolean,
    val popularRank: Int,
    val searchText: String
) {
    val dictionaryCode: String
        get() = canonicalDictionaryCode(pairCode)

    val sizeMegabytes: Double
        get() = sizeBytes.toDouble() / BYTES_PER_MEGABYTE

    fun formattedSizeMb(): String {
        val mb = sizeMegabytes
        return when {
            mb <= 0.0 -> "0.1"
            mb < 0.1 -> "0.1"
            else -> String.format(Locale.US, "%.1f", mb)
        }
    }

    fun matchesInstalled(installedDictionaries: List<DictionaryEntity>): Boolean {
        val canonical = dictionaryCode
        val hyphenCode = "freedict_${pairCode.lowercase(Locale.ROOT)}"
        val dashPrefix = "freedict-${pairCode.lowercase(Locale.ROOT)}"
        return installedDictionaries.any { dict ->
            val codeLower = dict.code.lowercase(Locale.ROOT)
            codeLower == canonical ||
                codeLower == hyphenCode ||
                codeLower.startsWith(dashPrefix) ||
                codeLower.startsWith("${canonical}_") ||
                (
                    codeLower.contains("freedict") &&
                        dict.sourceLanguage.equals(sourceCode, ignoreCase = true) &&
                        dict.targetLanguage.equals(targetCode, ignoreCase = true)
                    )
        }
    }

    companion object {
        private const val BYTES_PER_MEGABYTE = 1024.0 * 1024.0

        fun canonicalDictionaryCode(pairCode: String): String =
            "freedict_${pairCode.trim().lowercase(Locale.ROOT).replace('-', '_')}"
    }
}

enum class FreeDictDownloadPhase {
    DOWNLOADING,
    INDEXING
}

enum class OnboardingCatalogFilter {
    ALL,
    BILINGUAL,
    POPULAR
}

data class FreeDictDownloadState(
    val pairCode: String,
    val displayTitle: String,
    val phase: FreeDictDownloadPhase,
    val progressFraction: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val indexedEntries: Int = 0
)

data class FreeDictCatalogUiState(
    val isLoading: Boolean = false,
    val entries: List<FreeDictCatalogEntry> = emptyList(),
    val searchQuery: String = "",
    val errorMessage: String? = null,
    val activeDownload: FreeDictDownloadState? = null,
    val queuedPairCodes: Set<String> = emptySet()
) {
    val filteredEntries: List<FreeDictCatalogEntry>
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
 * Filtra e prioriza as entradas do catálogo FreeDict para o onboarding com base no filtro rápido
 * escolhido (`All`, `Bilingual`, `Popular`) e no idioma atual do sistema ([locale]).
 *
 * Quando o sistema está em um idioma diferente do inglês (ex.: `pt-BR`), pares envolvendo esse
 * idioma (especialmente `eng-por` e `por-eng`) são promovidos automaticamente para o topo.
 */
fun prioritizeCatalogForOnboarding(
    entries: List<FreeDictCatalogEntry>,
    locale: Locale = Locale.getDefault(),
    filter: OnboardingCatalogFilter = OnboardingCatalogFilter.ALL
): List<FreeDictCatalogEntry> {
    val systemIso3 = FreeDictLanguageNames.iso3CodesForLocale(locale)
    val shouldBoostSystemLanguage = systemIso3.isNotEmpty() && "eng" !in systemIso3

    val filtered = when (filter) {
        OnboardingCatalogFilter.ALL -> entries
        OnboardingCatalogFilter.BILINGUAL -> entries.filter {
            !it.sourceCode.equals(it.targetCode, ignoreCase = true)
        }
        OnboardingCatalogFilter.POPULAR -> entries.filter { entry ->
            entry.isPopular || (
                shouldBoostSystemLanguage &&
                    (entry.sourceCode in systemIso3 || entry.targetCode in systemIso3)
                )
        }
    }

    if (!shouldBoostSystemLanguage) {
        return filtered
    }

    fun localePriorityTier(entry: FreeDictCatalogEntry): Int = when {
        entry.sourceCode == "eng" && entry.targetCode in systemIso3 -> 0
        entry.sourceCode in systemIso3 && entry.targetCode == "eng" -> 1
        entry.sourceCode in systemIso3 || entry.targetCode in systemIso3 -> 2
        entry.isPopular -> 3
        else -> 4
    }

    return filtered.sortedWith(
        compareBy<FreeDictCatalogEntry>(
            { localePriorityTier(it) },
            { it.popularRank },
            { it.displayTitle.lowercase(Locale.ROOT) },
            { -it.headwords }
        )
    )
}
