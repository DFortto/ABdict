// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.export

import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class SavedWordsCsvExporterTest {

    @Test
    fun `exports UTF-8 BOM and strict two-column structure (Word, Meaning)`() {
        val entries = listOf(
            SavedWordEntity(
                id = 1L,
                word = "polity",
                dictionaryTitle = "Open English WordNet 2025",
                partOfSpeech = "noun",
                definitionSummary = "A politically organized unit."
            ),
            SavedWordEntity(
                id = 2L,
                word = "friendship",
                dictionaryTitle = "Open English WordNet 2025",
                partOfSpeech = "noun",
                definitionSummary = "The state of being friends."
            )
        )

        val baos = ByteArrayOutputStream()
        SavedWordsCsvExporter.writeCsv(
            savedWords = entries,
            outputStream = baos,
            wordHeader = "Word",
            meaningHeader = "Meaning"
        )
        val rawBytes = baos.toByteArray()

        // Confirma UTF-8 BOM (EF BB BF) nos 3 primeiros bytes
        assertTrue(rawBytes.size >= 3)
        assertEquals(0xEF.toByte(), rawBytes[0])
        assertEquals(0xBB.toByte(), rawBytes[1])
        assertEquals(0xBF.toByte(), rawBytes[2])

        val text = String(rawBytes, StandardCharsets.UTF_8)
        assertTrue(text.startsWith(SavedWordsCsvExporter.UTF8_BOM))

        val rows = parseRfc4180Csv(text.removePrefix(SavedWordsCsvExporter.UTF8_BOM))
        assertEquals(3, rows.size)
        assertEquals(listOf("Word", "Meaning"), rows[0])
        assertEquals(listOf("polity", "A politically organized unit."), rows[1])
        assertEquals(listOf("friendship", "The state of being friends."), rows[2])
    }

    @Test
    fun `escapes commas, semicolons, double quotes, newlines, and strips residual HTML`() {
        val entries = listOf(
            SavedWordEntity(
                id = 10L,
                word = "bank",
                dictionaryTitle = "WordNet",
                definitionSummary = "1. A financial institution, e.g. \"central bank\";\n2. <b>Sloping land</b> beside a river &amp; lake."
            )
        )

        val csv = SavedWordsCsvExporter.buildCsvContent(
            savedWords = entries,
            wordHeader = "Palavra",
            meaningHeader = "Significado"
        )
        val rows = parseRfc4180Csv(csv.removePrefix(SavedWordsCsvExporter.UTF8_BOM))

        assertEquals(2, rows.size)
        assertEquals(listOf("Palavra", "Significado"), rows[0])
        assertEquals(2, rows[1].size)
        assertEquals("bank", rows[1][0])
        assertEquals(
            "1. A financial institution, e.g. \"central bank\";\n2. Sloping land beside a river & lake.",
            rows[1][1]
        )
    }

    @Test
    fun `preserves accents, Unicode scripts, and IPA phonetic characters`() {
        val entries = listOf(
            SavedWordEntity(
                id = 20L,
                word = "efêmero",
                dictionaryTitle = "PT",
                definitionSummary = "Passagère, flüchtig, 儚い, عابر — /ˌsɪv.ə.laɪˈzeɪ.ʃən/"
            )
        )

        val baos = ByteArrayOutputStream()
        SavedWordsCsvExporter.writeCsv(entries, baos)
        val decoded = String(baos.toByteArray(), StandardCharsets.UTF_8)
        val rows = parseRfc4180Csv(decoded.removePrefix(SavedWordsCsvExporter.UTF8_BOM))

        assertEquals(2, rows.size)
        assertEquals("efêmero", rows[1][0])
        assertEquals("Passagère, flüchtig, 儚い, عابر — /ˌsɪv.ə.laɪˈzeɪ.ʃən/", rows[1][1])
    }

    @Test
    fun `defaultFileName follows ABdict_saved_words_YYYY-MM-DD csv pattern`() {
        val name = SavedWordsCsvExporter.defaultFileName()
        assertTrue(Regex("^ABdict_saved_words_\\d{4}-\\d{2}-\\d{2}\\.csv$").matches(name))
    }

    /**
     * Parser RFC 4180 minimalista para validar com rigor linhas e colunas (inclusive campos com `\n`).
     */
    private fun parseRfc4180Csv(content: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < content.length) {
            val ch = content[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < content.length && content[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.clear()
                    }
                    '\r' -> {
                        if (i + 1 < content.length && content[i + 1] == '\n') i++
                        currentRow.add(field.toString())
                        field.clear()
                        rows.add(currentRow.toList())
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.clear()
                        rows.add(currentRow.toList())
                        currentRow.clear()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow.toList())
        }
        return rows
    }
}
