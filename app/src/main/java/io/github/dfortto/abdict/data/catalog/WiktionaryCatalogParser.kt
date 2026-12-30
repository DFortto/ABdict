// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import java.net.URL
import java.util.Locale

/**
 * Entrada crua extraída de um bloco `{ ... }` do índice oficial `dictionaries.lua` do KOReader.
 */
data class WiktionaryLuaEntry(
    val name: String,
    val langIn: String,
    val langOut: String,
    val url: String
)

/**
 * Parser leve em Kotlin puro para o índice oficial `dictionaries.lua` mantido no KOReader pelo
 * autor do `wiktionary_stardict`.
 *
 * - Extrai blocos `{ ... }` via regex sem dependências externas.
 * - Seleciona exclusivamente entradas cuja `url` aponta para `wiktionary_stardict` e termina com
 *   `.tar.zst` (ignorando query strings como `?download=true`).
 * - Preserva a `url` exata vinda do arquivo, sem remontar caminhos manualmente.
 */
object WiktionaryCatalogParser {

    private val LUA_BLOCK_REGEX = Regex("""\{[^{}]*\}""", setOf(RegexOption.DOT_MATCHES_ALL))

    private fun fieldRegex(fieldName: String): Regex = Regex(
        pattern = """\b$fieldName\s*=\s*(?:"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)')""",
        option = RegexOption.DOT_MATCHES_ALL
    )

    private val NAME_FIELD_REGEX = fieldRegex("name")
    private val LANG_IN_FIELD_REGEX = fieldRegex("lang_in")
    private val LANG_OUT_FIELD_REGEX = fieldRegex("lang_out")
    private val URL_FIELD_REGEX = fieldRegex("url")

    /**
     * Faz parse de todos os blocos `{ ... }` do `dictionaries.lua` que correspondem a dicionários
     * `wiktionary_stardict` em formato `.tar.zst` (com ou sem `?download=true`).
     */
    fun parseRawBlocks(luaContent: String): List<WiktionaryLuaEntry> {
        if (luaContent.isBlank()) return emptyList()

        // Remove apenas linhas de comentário Lua (preservando URLs que contenham "--")
        val withoutCommentLines = luaContent
            .lineSequence()
            .filterNot { it.trimStart().startsWith("--") }
            .joinToString("\n")

        val entries = ArrayList<WiktionaryLuaEntry>()
        val seenUrls = HashSet<String>()

        for (blockMatch in LUA_BLOCK_REGEX.findAll(withoutCommentLines)) {
            val block = blockMatch.value
            val url = extractField(URL_FIELD_REGEX, block)?.trim() ?: continue
            if (!isVerifiedWiktionaryTarZstUrl(url)) continue
            if (!seenUrls.add(url)) continue

            val langIn = extractField(LANG_IN_FIELD_REGEX, block)
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
                ?: continue
            val langOut = extractField(LANG_OUT_FIELD_REGEX, block)
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
                ?: continue
            val name = extractField(NAME_FIELD_REGEX, block)?.trim().orEmpty()

            entries.add(
                WiktionaryLuaEntry(
                    name = name,
                    langIn = langIn,
                    langOut = langOut,
                    url = url
                )
            )
        }

        return entries
    }

    /**
     * Converte os blocos verificados do `dictionaries.lua` em [CatalogDictionary] prontos para o
     * catálogo multi-fonte do ABdict.
     */
    fun parseToCatalogDictionaries(
        luaContent: String,
        displayLocale: Locale = Locale.ENGLISH,
        popularRankMap: Map<String, Int> = emptyMap()
    ): List<CatalogDictionary> {
        val rawBlocks = parseRawBlocks(luaContent)
        if (rawBlocks.isEmpty()) return emptyList()

        val result = ArrayList<CatalogDictionary>(rawBlocks.size)
        val seenIds = HashSet<String>()

        for (entry in rawBlocks) {
            val sourceIso1 = FreeDictLanguageNames.normalizeToIso1(entry.langIn)
            val targetIso1 = FreeDictLanguageNames.normalizeToIso1(entry.langOut)
            val isBilingual = !entry.langIn.equals(entry.langOut, ignoreCase = true) &&
                !sourceIso1.equals(targetIso1, ignoreCase = true)

            val baseId = "wiktionary_${sourceIso1}_${targetIso1}"
            val id = if (seenIds.add(baseId)) {
                baseId
            } else {
                val edition = extractEditionTag(entry.url)
                val disambiguated = if (edition != null) "${baseId}_$edition" else "${baseId}_${seenIds.size}"
                var uniqueId = disambiguated
                var counter = 2
                while (!seenIds.add(uniqueId)) {
                    uniqueId = "${disambiguated}_$counter"
                    counter++
                }
                uniqueId
            }

            val sourceDisplay = FreeDictLanguageNames.formatCatalogLanguageLabel(entry.langIn, displayLocale)
            val targetDisplay = FreeDictLanguageNames.formatCatalogLanguageLabel(entry.langOut, displayLocale)
            val baseTitle = if (isBilingual) {
                "$sourceDisplay → $targetDisplay"
            } else {
                sourceDisplay
            }
            val title = if (id != baseId && entry.name.isNotBlank()) {
                val edition = extractEditionTag(entry.url)
                if (edition != null) "$baseTitle (${edition.uppercase(Locale.ROOT)})" else entry.name
            } else {
                baseTitle
            }

            val iso1Pair = "$sourceIso1-$targetIso1"
            val popularRank = popularRankMap[iso1Pair] ?: Int.MAX_VALUE
            val isPopular = popularRank != Int.MAX_VALUE

            val searchText = buildString {
                append(entry.langIn).append('-').append(entry.langOut).append(' ')
                append(iso1Pair).append(' ')
                append(title.lowercase(Locale.ROOT)).append(' ')
                if (entry.name.isNotBlank()) {
                    append(entry.name.lowercase(Locale.ROOT)).append(' ')
                }
                append(FreeDictLanguageNames.buildSearchAliases(entry.langIn, displayLocale)).append(' ')
                if (isBilingual) {
                    append(FreeDictLanguageNames.buildSearchAliases(entry.langOut, displayLocale)).append(' ')
                }
                append("wiktionary cc by-sa 4.0")
            }

            result.add(
                CatalogDictionary(
                    id = id,
                    title = title,
                    sourceLang = sourceIso1,
                    targetLang = targetIso1,
                    isBilingual = isBilingual,
                    sourceName = CatalogSource.WIKTIONARY.displayName,
                    source = CatalogSource.WIKTIONARY,
                    entryCount = null,
                    sizeBytes = null,
                    license = "CC BY-SA 4.0",
                    downloadUrl = entry.url,
                    version = null,
                    isPopular = isPopular,
                    popularRank = popularRank,
                    searchText = searchText
                )
            )
        }

        return result
    }

    /**
     * Valida que a URL aponta para `wiktionary_stardict` e termina com `.tar.zst` após remover
     * query strings (`?download=true`) e fragmentos.
     */
    internal fun isVerifiedWiktionaryTarZstUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) &&
            !trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return false
        }
        val cleanUrl = stripUrlQueryAndFragment(trimmed).lowercase(Locale.ROOT)
        return cleanUrl.contains("wiktionary_stardict") && cleanUrl.endsWith(".tar.zst")
    }

    internal fun stripUrlQueryAndFragment(urlOrFileName: String): String =
        urlOrFileName.substringBefore('?').substringBefore('#').trim()

    private fun extractEditionTag(url: String): String? {
        val path = runCatching { URL(url).path }.getOrDefault(stripUrlQueryAndFragment(url))
        val segments = path.split('/').filter { it.isNotBlank() }
        // Ex.: .../resolve/latest/es/de-es.tar.zst -> segmento pai "es"
        val parent = segments.getOrNull(segments.size - 2)?.lowercase(Locale.ROOT) ?: return null
        return parent.takeIf { it.length in 2..6 && it.all { ch -> ch.isLetter() || ch == '_' || ch == '-' } && it != "latest" }
    }

    private fun extractField(regex: Regex, block: String): String? {
        val match = regex.find(block) ?: return null
        val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
        return unescapeLuaString(raw)
    }

    private fun unescapeLuaString(raw: String): String = raw
        .replace("\\\"", "\"")
        .replace("\\'", "'")
        .replace("\\\\", "\\")
}
