// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.parser

import io.github.dfortto.abdict.data.SafeLog
import io.github.dfortto.abdict.domain.parser.DictionaryFormat
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryMetadata
import io.github.dfortto.abdict.domain.parser.DictionaryParseException
import io.github.dfortto.abdict.domain.parser.DictionaryParser
import io.github.dfortto.abdict.domain.parser.ParsedDictionaryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream

/**
 * Implementação de referência de [DictionaryParser] para dicionários tabulados (`.tsv`, `.tab`, `.tsv.gz`, `.tab.gz`).
 *
 * Formato aceito:
 * - Suporte transparente a streaming GZIP (detectado automaticamente pelos magic bytes `0x1F 0x8B`).
 * - Linhas iniciadas por `#` no topo são lidas como metadados (`#title=...`, `#source_lang=en`, `#entries=...`, etc.).
 * - Demais linhas não vazias seguem colunas separadas por TAB (`\t`):
 *   `headword \t definition \t phonetic? \t partOfSpeech? \t examples(;)? \t synonyms(,)? \t etymology?`
 * - Sequências literais `\n` dentro da coluna `definition` são convertidas em quebras de linha reais.
 */
class TsvDictionaryParser : DictionaryParser {

    override val supportedFormats: Set<DictionaryFormat> = setOf(DictionaryFormat.TSV)

    override fun canParse(fileName: String, magicBytes: ByteArray?): Boolean {
        val lower = fileName.lowercase()
        if (lower.endsWith(".tsv.gz") || lower.endsWith(".tab.gz")) {
            return true
        }
        val ext = lower.substringAfterLast('.', missingDelimiterValue = "")
        return ext in DictionaryFormat.TSV.extensions
    }

    override suspend fun parseMetadata(
        fileName: String,
        source: DictionaryInputSource
    ): DictionaryMetadata {
        val headers = mutableMapOf<String, String>()
        openUtf8Reader(source).useLines { lines ->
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

        val baseName = fileName
            .removeSuffix(".gz")
            .removeSuffix(".GZ")
            .substringBeforeLast('.')
        val fallbackCode = baseName.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
        return DictionaryMetadata(
            code = headers["code"] ?: fallbackCode.ifEmpty { "tsv_dict" },
            title = headers["title"] ?: baseName.ifEmpty { fileName },
            sourceLanguage = headers["source_lang"] ?: "en",
            targetLanguage = headers["target_lang"] ?: "en",
            version = headers["version"] ?: "1.0",
            author = headers["author"],
            description = headers["description"],
            estimatedEntryCount = headers["entries"]?.toIntOrNull(),
            format = DictionaryFormat.TSV
        )
    }

    override fun parseEntries(source: DictionaryInputSource): Flow<ParsedDictionaryEntry> = flow {
        var skippedRows = 0L
        openUtf8Reader(source).use { reader ->
            var lineNumber = 0L
            while (true) {
                val rawLine = reader.readLine() ?: break
                lineNumber++

                // Registro corrompido nunca aborta a importação inteira: é ignorado e registrado.
                val entry: ParsedDictionaryEntry? = try {
                    parseLine(rawLine, lineNumber)
                } catch (e: DictionaryParseException) {
                    skippedRows++
                    SafeLog.w("TSV: linha ignorada — ${e.message}")
                    null
                } catch (e: RuntimeException) {
                    skippedRows++
                    SafeLog.w("TSV: linha $lineNumber ignorada por erro inesperado: ${e.javaClass.simpleName}", e)
                    null
                }

                if (entry != null) emit(entry)
            }
        }
        if (skippedRows > 0) {
            SafeLog.w("TSV: importação concluída com $skippedRows linha(s) malformada(s) ignorada(s).")
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Converte uma linha em verbete. Retorna `null` para linhas vazias/comentários e lança
     * [DictionaryParseException] para linhas malformadas (tratadas pelo chamador).
     */
    private fun parseLine(rawLine: String, lineNumber: Long): ParsedDictionaryEntry? {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) return null

        val cols = rawLine.split('\t')
        if (cols.size < 2) {
            throw DictionaryParseException(
                message = "Esperado ao menos 2 colunas (headword e definition) separadas por TAB.",
                lineNumber = lineNumber
            )
        }

        val headword = cols[0].trim()
        val definition = cols[1].trim().replace("\\n", "\n")
        if (headword.isEmpty() || definition.isEmpty()) {
            throw DictionaryParseException(
                message = "Os campos 'headword' e 'definition' não podem estar vazios.",
                lineNumber = lineNumber
            )
        }

        return ParsedDictionaryEntry(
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
    }

    private suspend fun openUtf8Reader(source: DictionaryInputSource): BufferedReader {
        val rawStream: InputStream = source.openStream()
        val buffered = BufferedInputStream(rawStream, STREAM_BUFFER_SIZE)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val decodedStream: InputStream = if (b0 == GZIP_MAGIC_0 && b1 == GZIP_MAGIC_1) {
            GZIPInputStream(buffered, STREAM_BUFFER_SIZE)
        } else {
            buffered
        }
        return BufferedReader(InputStreamReader(decodedStream, StandardCharsets.UTF_8), STREAM_BUFFER_SIZE)
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 64 * 1024
        private const val GZIP_MAGIC_0 = 0x1F
        private const val GZIP_MAGIC_1 = 0x8B
    }
}
