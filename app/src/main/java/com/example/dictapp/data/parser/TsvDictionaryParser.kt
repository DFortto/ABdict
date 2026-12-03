// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package com.example.dictapp.data.parser

import com.example.dictapp.domain.parser.DictionaryFormat
import com.example.dictapp.domain.parser.DictionaryInputSource
import com.example.dictapp.domain.parser.DictionaryMetadata
import com.example.dictapp.domain.parser.DictionaryParseException
import com.example.dictapp.domain.parser.DictionaryParser
import com.example.dictapp.domain.parser.ParsedDictionaryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.nio.charset.StandardCharsets

/**
 * Implementação de referência de [DictionaryParser] para dicionários tabulados (`.tsv` / `.tab`).
 *
 * Formato aceito:
 * - Linhas iniciadas por `#` no topo são lidas como metadados (`#title=...`, `#source_lang=pt-BR`, etc.).
 * - Demais linhas não vazias seguem colunas separadas por TAB (`\t`):
 *   `headword \t definition \t phonetic? \t partOfSpeech? \t examples(;)? \t synonyms(,)? \t etymology?`
 */
class TsvDictionaryParser : DictionaryParser {

    override val supportedFormats: Set<DictionaryFormat> = setOf(DictionaryFormat.TSV)

    override fun canParse(fileName: String, magicBytes: ByteArray?): Boolean {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext in DictionaryFormat.TSV.extensions
    }

    override suspend fun parseMetadata(
        fileName: String,
        source: DictionaryInputSource
    ): DictionaryMetadata {
        val headers = mutableMapOf<String, String>()
        source.openStream().bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (!trimmed.startsWith("#")) break
                val keyValue = trimmed.removePrefix("#").split("=", limit = 2)
                if (keyValue.size == 2) {
                    headers[keyValue[0].trim().lowercase()] = keyValue[1].trim()
                }
            }
        }

        val fallbackCode = fileName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9_-]"), "_")
        return DictionaryMetadata(
            code = headers["code"] ?: fallbackCode.ifEmpty { "tsv_dict" },
            title = headers["title"] ?: fileName.substringBeforeLast('.'),
            sourceLanguage = headers["source_lang"] ?: "pt-BR",
            targetLanguage = headers["target_lang"] ?: "pt-BR",
            version = headers["version"] ?: "1.0",
            author = headers["author"],
            description = headers["description"],
            estimatedEntryCount = headers["entries"]?.toIntOrNull(),
            format = DictionaryFormat.TSV
        )
    }

    override fun parseEntries(source: DictionaryInputSource): Flow<ParsedDictionaryEntry> = flow {
        source.openStream().bufferedReader(StandardCharsets.UTF_8).use { reader ->
            var lineNumber = 0L
            while (true) {
                val rawLine = reader.readLine() ?: break
                lineNumber++
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue

                val cols = rawLine.split('\t')
                if (cols.size < 2) {
                    throw DictionaryParseException(
                        message = "Esperado ao menos 2 colunas (headword e definition) separadas por TAB.",
                        lineNumber = lineNumber
                    )
                }

                val headword = cols[0].trim()
                val definition = cols[1].trim()
                if (headword.isEmpty() || definition.isEmpty()) {
                    throw DictionaryParseException(
                        message = "Os campos 'headword' e 'definition' não podem estar vazios.",
                        lineNumber = lineNumber
                    )
                }

                emit(
                    ParsedDictionaryEntry(
                        headword = headword,
                        definition = definition,
                        phonetic = cols.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() },
                        partOfSpeech = cols.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() },
                        examples = cols.getOrNull(4)
                            ?.split(';')
                            ?.map { it.trim() }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty(),
                        synonyms = cols.getOrNull(5)
                            ?.split(',')
                            ?.map { it.trim() }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty(),
                        etymology = cols.getOrNull(6)?.trim()?.takeIf { it.isNotEmpty() }
                    )
                )
            }
        }
    }.flowOn(Dispatchers.IO)
}
