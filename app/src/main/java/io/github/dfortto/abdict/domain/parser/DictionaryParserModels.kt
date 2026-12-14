// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.domain.parser

/**
 * Formatos conhecidos de arquivos de dicionário.
 */
enum class DictionaryFormat(
    val id: String,
    val displayName: String,
    val extensions: Set<String>
) {
    BGL("bgl", "Babylon Glossary (.bgl)", setOf("bgl")),
    LD2("ld2", "Lingoes Dictionary (.ld2)", setOf("ld2")),
    STARDICT("stardict", "StarDict (.ifo/.zip/.tar.zst/.tar.xz/.tar.bz2/.tar.gz)", setOf("ifo", "dict", "dz", "tbz2", "txz", "tgz", "tzst", "zip")),
    DSL("dsl", "ABBYY Lingvo DSL (.dsl)", setOf("dsl")),
    JSONL("jsonl", "JSON Lines (.jsonl)", setOf("jsonl", "ndjson")),
    TSV("tsv", "Tab-Separated Values (.tsv/.tab/.tsv.gz)", setOf("tsv", "tab")),
    MDICT("mdict", "MDict (.mdx)", setOf("mdx")),
    CUSTOM("custom", "Formato Personalizado", emptySet());

    companion object {
        fun fromFileName(fileName: String): DictionaryFormat? {
            val lower = fileName.lowercase()
            if (lower.endsWith(".tar.bz2") ||
                lower.endsWith(".tbz2") ||
                lower.endsWith(".tar.xz") ||
                lower.endsWith(".txz") ||
                lower.endsWith(".tar.gz") ||
                lower.endsWith(".tgz") ||
                lower.endsWith(".tar.zst") ||
                lower.endsWith(".tzst") ||
                lower.endsWith(".zip")
            ) {
                return STARDICT
            }
            if (lower.endsWith(".tsv.gz") || lower.endsWith(".tab.gz")) {
                return TSV
            }
            val ext = lower.substringAfterLast('.', missingDelimiterValue = "")
            if (ext.isEmpty()) return null
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}

/**
 * Cabeçalho e metadados descritivos extraídos de um arquivo de dicionário antes ou durante a importação.
 */
data class DictionaryMetadata(
    val code: String,
    val title: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val version: String = "1.0",
    val author: String? = null,
    val description: String? = null,
    val estimatedEntryCount: Int? = null,
    val format: DictionaryFormat = DictionaryFormat.CUSTOM
)

/**
 * Representação agnóstica de formato de um verbete extraído pelo [DictionaryParser].
 */
data class ParsedDictionaryEntry(
    val headword: String,
    val definition: String,
    val definitionHtml: String? = null,
    val phonetic: String? = null,
    val partOfSpeech: String? = null,
    val examples: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val etymology: String? = null
)

/**
 * Exceção de domínio lançada quando um arquivo de dicionário é inválido ou está corrompido.
 */
class DictionaryParseException(
    message: String,
    val lineNumber: Long? = null,
    cause: Throwable? = null
) : Exception(
    if (lineNumber != null) "Erro de parsing na linha $lineNumber: $message" else message,
    cause
)
