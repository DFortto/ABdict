// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.export

import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Gerador de planilha CSV (RFC 4180) em Kotlin puro, com UTF-8 BOM (`\uFEFF`) para abertura
 * imediata sem caracteres corrompidos no Microsoft Excel, Google Sheets e LibreOffice Calc.
 *
 * Estrutura fixa de 2 colunas:
 * - Coluna 1 (A): Palavra favoritada
 * - Coluna 2 (B): Significado/definição correspondente (sem tags HTML residuais)
 */
object SavedWordsCsvExporter {

    const val UTF8_BOM = "\uFEFF"
    private const val CRLF = "\r\n"

    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val NUMERIC_ENTITY_REGEX = Regex("&#(\\d+);")
    private val HEX_ENTITY_REGEX = Regex("&#x([0-9a-fA-F]+);")

    fun defaultFileName(nowMillis: Long = System.currentTimeMillis()): String {
        val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        return "ABdict_saved_words_$dateStamp.csv"
    }

    fun buildCsvContent(
        savedWords: List<SavedWordEntity>,
        wordHeader: String = "Word",
        meaningHeader: String = "Meaning"
    ): String = buildString {
        append(UTF8_BOM)
        append(escapeCsvField(wordHeader))
        append(',')
        append(escapeCsvField(meaningHeader))
        append(CRLF)

        for (entry in savedWords) {
            val cleanWord = cleanCellText(entry.word)
            val cleanMeaning = cleanCellText(entry.definitionSummary)
            append(escapeCsvField(cleanWord))
            append(',')
            append(escapeCsvField(cleanMeaning))
            append(CRLF)
        }
    }

    fun writeCsv(
        savedWords: List<SavedWordEntity>,
        outputStream: OutputStream,
        wordHeader: String = "Word",
        meaningHeader: String = "Meaning"
    ) {
        val content = buildCsvContent(
            savedWords = savedWords,
            wordHeader = wordHeader,
            meaningHeader = meaningHeader
        )
        outputStream.write(content.toByteArray(StandardCharsets.UTF_8))
        outputStream.flush()
    }

    internal fun escapeCsvField(raw: String): String {
        val needsQuoting = raw.any { ch ->
            ch == ',' || ch == ';' || ch == '"' || ch == '\n' || ch == '\r'
        } || (raw.isNotEmpty() && (raw.first().isWhitespace() || raw.last().isWhitespace()))

        if (!needsQuoting) return raw

        return buildString(raw.length + 4) {
            append('"')
            for (ch in raw) {
                if (ch == '"') append("\"\"") else append(ch)
            }
            append('"')
        }
    }

    internal fun cleanCellText(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutTags = if (raw.contains('<') && raw.contains('>')) {
            raw
                .replace(Regex("(?i)<br\\s*/?>"), "\n")
                .replace(Regex("(?i)</p>"), "\n")
                .replace(HTML_TAG_REGEX, "")
        } else {
            raw
        }

        val decodedNamed = withoutTags
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")

        val decodedNumeric = NUMERIC_ENTITY_REGEX.replace(decodedNamed) { match ->
            match.groupValues[1].toIntOrNull()?.let { cp ->
                runCatching { String(Character.toChars(cp)) }.getOrNull()
            } ?: match.value
        }

        val decodedHex = HEX_ENTITY_REGEX.replace(decodedNumeric) { match ->
            match.groupValues[1].toIntOrNull(16)?.let { cp ->
                runCatching { String(Character.toChars(cp)) }.getOrNull()
            } ?: match.value
        }

        return decodedHex.trim()
    }
}
