// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.components

import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeDictFormatterTest {

    @Test
    fun `compacts FreeDict noun with orphan bullets and stacks short translations on one line`() {
        val rawFreeDictText = """
            /əˈɹeɪndʒmənt/


            noun

            •

            •
            arreglo

            •
            acotejo

            •
            arreglada
        """.trimIndent()

        val entry = sampleResult(
            dictionaryId = 10L,
            dictionaryTitle = "English → Spanish",
            headword = "arrangement",
            definition = rawFreeDictText
        )
        val freeDictEntity = DictionaryEntity(
            id = 10L,
            code = "freedict_eng_spa",
            title = "English → Spanish",
            sourceLanguage = "eng",
            targetLanguage = "spa",
            author = "FreeDict • CC BY-SA 3.0"
        )

        val formatted = FreeDictFormatter.formatIfFreeDict(entry = entry, dictionary = freeDictEntity)
        assertNotNull(formatted)
        formatted!!

        assertEquals("/əˈɹeɪndʒmənt/", formatted.inlinePhonetic)
        assertEquals(1, formatted.sections.size)
        assertEquals("noun", formatted.sections[0].partOfSpeech)
        assertEquals(1, formatted.sections[0].lines.size)
        assertEquals("arreglo, acotejo, arreglada", formatted.sections[0].lines[0].text)

        // Saída final não contém marcadores órfãos nem linhas em branco excedentes
        assertFalse(formatted.plainCompactText.contains("•"))
        assertFalse(formatted.plainCompactText.contains("\n\n"))
        assertTrue(formatted.plainCompactText.contains("noun"))
        assertTrue(formatted.plainCompactText.contains("arreglo, acotejo, arreglada"))
    }

    @Test
    fun `compacts FreeDict HTML with empty li tags and collapses spacing`() {
        val rawHtml = """
            <p>/əˈɹeɪndʒmənt/</p>
            <p><br/></p>
            <p><i>noun</i></p>
            <ul>
              <li></li>
              <li><p>arreglo</p></li>
              <li><p>acotejo</p></li>
              <li><p>arreglada</p></li>
            </ul>
        """.trimIndent()

        val entry = sampleResult(
            dictionaryId = 11L,
            dictionaryTitle = "English → Spanish",
            headword = "arrangement",
            definition = "arreglo acotejo arreglada",
            definitionHtml = rawHtml
        )

        // Também deve detectar automaticamente como FreeDict mesmo sem DictionaryEntity (dicionário já instalado)
        val formatted = FreeDictFormatter.formatIfFreeDict(entry = entry, dictionary = null)
        assertNotNull(formatted)
        formatted!!

        assertEquals("/əˈɹeɪndʒmənt/", formatted.inlinePhonetic)
        assertEquals(1, formatted.sections.size)
        assertEquals("noun", formatted.sections[0].partOfSpeech)
        assertEquals("arreglo, acotejo, arreglada", formatted.sections[0].lines[0].text)
        assertFalse(formatted.plainCompactText.contains("•"))
        assertFalse(formatted.plainCompactText.contains("\n\n"))
    }

    @Test
    fun `preserves numbered senses and example sentences in compact lines`() {
        val rawText = """
            noun

            1.
            •
            arreglo
            •
            acotejo
            •
            arreglada

            2.
            •
            acuerdo
            •
            convenio
            "They reached a friendly arrangement."
        """.trimIndent()

        val formatted = FreeDictFormatter.formatRawText(rawText)
        assertEquals(1, formatted.sections.size)
        assertEquals("noun", formatted.sections[0].partOfSpeech)

        val lines = formatted.sections[0].lines
        assertEquals(3, lines.size)
        assertEquals("1", lines[0].senseNumber)
        assertEquals("arreglo, acotejo, arreglada", lines[0].text)
        assertFalse(lines[0].isExample)

        assertEquals("2", lines[1].senseNumber)
        assertEquals("acuerdo, convenio", lines[1].text)
        assertFalse(lines[1].isExample)

        assertNull(lines[2].senseNumber)
        assertEquals("\"They reached a friendly arrangement.\"", lines[2].text)
        assertTrue(lines[2].isExample)
        assertTrue(formatted.plainCompactText.contains("1. arreglo, acotejo, arreglada"))
        assertTrue(formatted.plainCompactText.contains("2. acuerdo, convenio"))
    }

    @Test
    fun `detects already-installed FreeDict entries via structural orphan bullet fallback`() {
        val legacyEntry = sampleResult(
            dictionaryId = 99L,
            dictionaryTitle = "English-Spanish",
            headword = "arrangement",
            definition = "noun\n\n•\narreglo\n•\nacotejo"
        )
        // Dicionário importado antes da atualização sem a palavra "FreeDict" no título/código
        val legacyDict = DictionaryEntity(
            id = 99L,
            code = "stardict_eng_spa_legacy",
            title = "English-Spanish",
            sourceLanguage = "en",
            targetLanguage = "es"
        )

        assertTrue(FreeDictFormatter.isFreeDictEntry(legacyEntry, legacyDict))
        val formatted = FreeDictFormatter.formatIfFreeDict(legacyEntry, legacyDict)
        assertNotNull(formatted)
        assertEquals("arreglo, acotejo", formatted!!.sections[0].lines[0].text)
    }

    @Test
    fun `does not apply compaction to WordNet, Wiktionary, reader_dict, Babylon, or Lingoes`() {
        val bulletLikeBody = "noun\n\n•\narrangement\n•\nplan"

        val wordNetDict = DictionaryEntity(
            id = 1L,
            code = "oewn_2025_en",
            title = "Open English WordNet 2025",
            sourceLanguage = "en",
            targetLanguage = "en",
            author = "Global WordNet Association"
        )
        val wordNetEntry = sampleResult(
            dictionaryId = 1L,
            dictionaryTitle = wordNetDict.title,
            headword = "arrangement",
            definition = bulletLikeBody
        )
        assertFalse(FreeDictFormatter.isFreeDictEntry(wordNetEntry, wordNetDict))
        assertNull(FreeDictFormatter.formatIfFreeDict(wordNetEntry, wordNetDict))

        val wiktionaryDict = DictionaryEntity(
            id = 2L,
            code = "wiktionary_en_pt",
            title = "English → Portuguese",
            sourceLanguage = "en",
            targetLanguage = "pt",
            author = "Wiktionary • CC BY-SA 4.0"
        )
        val wiktionaryEntry = sampleResult(
            dictionaryId = 2L,
            dictionaryTitle = wiktionaryDict.title,
            headword = "arrangement",
            definition = bulletLikeBody
        )
        assertFalse(FreeDictFormatter.isFreeDictEntry(wiktionaryEntry, wiktionaryDict))
        assertNull(FreeDictFormatter.formatIfFreeDict(wiktionaryEntry, wiktionaryDict))

        val readerDict = DictionaryEntity(
            id = 3L,
            code = "readerdict_en_en",
            title = "English",
            sourceLanguage = "en",
            targetLanguage = "en",
            author = "reader.dict • CC BY-SA / MIT"
        )
        val readerEntry = sampleResult(
            dictionaryId = 3L,
            dictionaryTitle = readerDict.title,
            headword = "arrangement",
            definition = bulletLikeBody
        )
        assertFalse(FreeDictFormatter.isFreeDictEntry(readerEntry, readerDict))
        assertNull(FreeDictFormatter.formatIfFreeDict(readerEntry, readerDict))

        // Mesmo quando sourceName explícito for "Wiktionary", nunca compacta
        assertFalse(
            FreeDictFormatter.isFreeDictEntry(
                entry = wiktionaryEntry,
                dictionary = null,
                sourceName = "Wiktionary"
            )
        )
        assertNull(
            FreeDictFormatter.formatIfFreeDict(
                entry = wiktionaryEntry,
                dictionary = null,
                sourceName = "Wiktionary"
            )
        )
    }

    private fun sampleResult(
        dictionaryId: Long,
        dictionaryTitle: String,
        headword: String,
        definition: String,
        definitionHtml: String? = null
    ): DictionarySearchResult = DictionarySearchResult(
        id = 1L,
        dictionaryId = dictionaryId,
        dictionaryTitle = dictionaryTitle,
        headword = headword,
        phonetic = null,
        partOfSpeech = null,
        definition = definition,
        definitionHtml = definitionHtml,
        examples = null,
        synonyms = null,
        etymology = null,
        matchedSnippet = null,
        relevanceScore = -5.0
    )
}
