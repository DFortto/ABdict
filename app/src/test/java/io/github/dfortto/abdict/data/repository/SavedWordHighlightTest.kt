// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.repository

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import io.github.dfortto.abdict.data.local.AppDatabase
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.HighlightColor
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SavedWordHighlightTest {

    @Test
    fun `repository updates and persists highlightColor for saved words`() = runTest {
        val fakeSavedWordDao = InMemorySavedWordDao()
        val repository = DictionaryRepository(
            database = null,
            dao = StubDictionaryDao(),
            savedWordDao = fakeSavedWordDao,
            parserRegistry = DictionaryParserRegistry()
        )

        val firstId = fakeSavedWordDao.insertSavedWord(
            SavedWordEntity(
                word = "polity",
                dictionaryTitle = "Open English WordNet 2025",
                partOfSpeech = "noun",
                definitionSummary = "A politically organized unit."
            )
        )
        val secondId = fakeSavedWordDao.insertSavedWord(
            SavedWordEntity(
                word = "friendship",
                dictionaryTitle = "Open English WordNet 2025",
                partOfSpeech = "noun",
                definitionSummary = "The state of being friends."
            )
        )

        // Valor padrão deve ser NONE
        val initial = repository.observeAllSavedWords().first()
        assertEquals(HighlightColor.NONE, initial.first { it.id == firstId }.resolvedHighlightColor)
        assertEquals(HighlightColor.NONE, initial.first { it.id == secondId }.resolvedHighlightColor)

        // Atualiza cores distintas e verifica persistência no DAO
        repository.updateHighlightColor(firstId, HighlightColor.PINK)
        repository.updateHighlightColor(secondId, HighlightColor.YELLOW)

        val afterColorUpdate = repository.observeAllSavedWords().first()
        assertEquals("PINK", afterColorUpdate.first { it.id == firstId }.highlightColor)
        assertEquals(HighlightColor.PINK, afterColorUpdate.first { it.id == firstId }.resolvedHighlightColor)
        assertEquals("YELLOW", afterColorUpdate.first { it.id == secondId }.highlightColor)
        assertEquals(HighlightColor.YELLOW, afterColorUpdate.first { it.id == secondId }.resolvedHighlightColor)

        // Troca para verde/azul e depois remove o destaque (NONE)
        repository.updateHighlightColor(firstId, HighlightColor.GREEN)
        repository.updateHighlightColor(secondId, HighlightColor.BLUE)
        val afterSecondUpdate = repository.observeAllSavedWords().first()
        assertEquals(HighlightColor.GREEN, afterSecondUpdate.first { it.id == firstId }.resolvedHighlightColor)
        assertEquals(HighlightColor.BLUE, afterSecondUpdate.first { it.id == secondId }.resolvedHighlightColor)

        repository.updateHighlightColor(firstId, HighlightColor.NONE)
        val afterClear = repository.observeAllSavedWords().first()
        assertEquals(HighlightColor.NONE, afterClear.first { it.id == firstId }.resolvedHighlightColor)
        assertEquals(HighlightColor.BLUE, afterClear.first { it.id == secondId }.resolvedHighlightColor)
    }

    @Test
    fun `HighlightColor fromStorage safely resolves valid, lowercase, null and unknown strings`() {
        assertEquals(HighlightColor.YELLOW, HighlightColor.fromStorage("YELLOW"))
        assertEquals(HighlightColor.GREEN, HighlightColor.fromStorage("green"))
        assertEquals(HighlightColor.BLUE, HighlightColor.fromStorage(" Blue "))
        assertEquals(HighlightColor.PINK, HighlightColor.fromStorage("pink"))
        assertEquals(HighlightColor.NONE, HighlightColor.fromStorage("NONE"))
        assertEquals(HighlightColor.NONE, HighlightColor.fromStorage(null))
        assertEquals(HighlightColor.NONE, HighlightColor.fromStorage("invalid_color"))
    }

    @Test
    fun `MIGRATION_4_5 alters saved_words non-destructively with default NONE`() = runTest {
        val executedSql = mutableListOf<String>()
        val recordingConnection = object : SQLiteConnection {
            override fun prepare(sql: String): SQLiteStatement {
                executedSql.add(sql)
                return object : SQLiteStatement {
                    override fun bindBlob(index: Int, value: ByteArray) = Unit
                    override fun bindDouble(index: Int, value: Double) = Unit
                    override fun bindLong(index: Int, value: Long) = Unit
                    override fun bindText(index: Int, value: String) = Unit
                    override fun bindNull(index: Int) = Unit
                    override fun getBlob(index: Int): ByteArray = ByteArray(0)
                    override fun getDouble(index: Int): Double = 0.0
                    override fun getLong(index: Int): Long = 0L
                    override fun getText(index: Int): String = ""
                    override fun isNull(index: Int): Boolean = true
                    override fun getColumnCount(): Int = 0
                    override fun getColumnName(index: Int): String = ""
                    override fun getColumnType(index: Int): Int = 0
                    override fun step(): Boolean = false
                    override fun reset() = Unit
                    override fun clearBindings() = Unit
                    override fun close() = Unit
                }
            }

            override fun close() = Unit
        }

        AppDatabase.MIGRATION_4_5.migrate(recordingConnection)

        assertEquals(1, executedSql.size)
        val sql = executedSql.single()
        assertTrue(sql.contains("ALTER TABLE saved_words", ignoreCase = true))
        assertTrue(sql.contains("ADD COLUMN highlight_color TEXT NOT NULL DEFAULT 'NONE'", ignoreCase = true))
    }

    @Test
    fun `pickRandomHighlightColor always picks an active color and avoids repeating lastUsedColor`() {
        val rng = Random(seed = 42)
        for (lastColor in HighlightColor.ACTIVE_COLORS) {
            repeat(50) {
                val picked = HighlightColor.pickRandomHighlightColor(
                    lastUsedColor = lastColor,
                    random = rng
                )
                assertTrue(picked in HighlightColor.ACTIVE_COLORS)
                assertNotEquals(HighlightColor.NONE, picked)
                assertNotEquals(lastColor, picked)
            }
        }

        // Mesmo quando lastUsedColor for null ou NONE, sempre sorteia uma das 4 cores ativas
        repeat(30) {
            assertTrue(HighlightColor.pickRandomHighlightColor(null, rng) in HighlightColor.ACTIVE_COLORS)
            assertTrue(HighlightColor.pickRandomHighlightColor(HighlightColor.NONE, rng) in HighlightColor.ACTIVE_COLORS)
        }
    }

    @Test
    fun `toggleSavedWord assigns random active highlight color automatically without consecutive duplicates`() = runTest {
        val fakeSavedWordDao = InMemorySavedWordDao()
        val repository = DictionaryRepository(
            database = null,
            dao = StubDictionaryDao(),
            savedWordDao = fakeSavedWordDao,
            parserRegistry = DictionaryParserRegistry()
        )

        val words = listOf("polity", "friendship", "nectariferous", "alexandria", "ephemeral", "lexicon")
        var previousColor: HighlightColor? = null

        for ((index, word) in words.withIndex()) {
            repository.toggleSavedWord(
                DictionarySearchResult(
                    id = index + 1L,
                    dictionaryId = 1L,
                    dictionaryTitle = "Open English WordNet 2025",
                    headword = word,
                    phonetic = null,
                    partOfSpeech = "noun",
                    definition = "Definition of $word",
                    definitionHtml = null,
                    examples = null,
                    synonyms = null,
                    etymology = null,
                    matchedSnippet = null,
                    relevanceScore = -1.0
                )
            )
            val saved = repository.observeAllSavedWords().first().first { it.word == word }
            val assigned = saved.resolvedHighlightColor
            assertTrue("Expected active highlight color for $word", assigned in HighlightColor.ACTIVE_COLORS)
            assertNotEquals(HighlightColor.NONE, assigned)
            if (previousColor != null) {
                assertNotEquals("Consecutive saved words should not share $previousColor", previousColor, assigned)
            }
            previousColor = assigned
        }
    }

    private class InMemorySavedWordDao : SavedWordDao {
        private var nextId = 1L
        private val items = MutableStateFlow<List<SavedWordEntity>>(emptyList())

        override suspend fun insertSavedWord(savedWord: SavedWordEntity): Long {
            val assignedId = if (savedWord.id > 0L) savedWord.id else nextId++
            val stored = savedWord.copy(id = assignedId)
            items.value = items.value.filterNot { it.id == assignedId } + stored
            return assignedId
        }

        override suspend fun deleteById(id: Long) {
            items.value = items.value.filterNot { it.id == id }
        }

        override suspend fun updateHighlightColor(id: Long, highlightColor: String) {
            items.value = items.value.map { entry ->
                if (entry.id == id) entry.copy(highlightColor = highlightColor) else entry
            }
        }

        override suspend fun getMostRecentHighlightColor(): String? =
            items.value.maxWithOrNull(compareBy<SavedWordEntity>({ it.savedAtEpochMillis }, { it.id }))?.highlightColor

        override suspend fun deleteByWordAndDictionary(word: String, dictionaryTitle: String) {
            items.value = items.value.filterNot {
                it.word.equals(word, ignoreCase = true) && it.dictionaryTitle == dictionaryTitle
            }
        }

        override fun observeIsWordSaved(word: String, dictionaryTitle: String): Flow<Boolean> =
            items.map { list ->
                list.any { it.word.equals(word, ignoreCase = true) && it.dictionaryTitle == dictionaryTitle }
            }

        override suspend fun isWordSavedOnce(word: String, dictionaryTitle: String): Boolean =
            items.value.any { it.word.equals(word, ignoreCase = true) && it.dictionaryTitle == dictionaryTitle }

        override fun observeAllSavedWords(): Flow<List<SavedWordEntity>> = items

        override fun observeFilteredSavedWords(query: String): Flow<List<SavedWordEntity>> =
            items.map { list ->
                list.filter {
                    it.word.contains(query, ignoreCase = true) ||
                        it.definitionSummary.contains(query, ignoreCase = true) ||
                        it.dictionaryTitle.contains(query, ignoreCase = true)
                }
            }
    }

    private class StubDictionaryDao : DictionaryDao {
        override suspend fun insertDictionary(dictionary: DictionaryEntity): Long = 1L
        override suspend fun insertEntries(entries: List<DictionaryEntryEntity>) = Unit
        override suspend fun updateDictionaryEntryCount(dictionaryId: Long, count: Int) = Unit
        override suspend fun getMaxDisplayOrder(): Int? = null
        override suspend fun updateDictionaryDisplayOrder(dictionaryId: Long, displayOrder: Int) = Unit
        override suspend fun updateDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean) = Unit
        override fun observeDictionaries(): Flow<List<DictionaryEntity>> = flowOf(emptyList())
        override suspend fun findDictionaryByCode(code: String): DictionaryEntity? = null
        override suspend fun countAllEntries(): Long = 0L
        override fun searchEntriesFts(
            ftsQuery: String,
            exactTerm: String,
            dictionaryId: Long?,
            limit: Int
        ): Flow<List<DictionarySearchResult>> = flowOf(emptyList())
        override suspend fun lookupPopupEntriesFts(
            ftsQuery: String,
            exactTerm: String,
            dictionaryId: Long?,
            limit: Int
        ): List<DictionarySearchResult> = emptyList()
        override fun observeRecentOrAlphabeticalEntries(
            dictionaryId: Long?,
            limit: Int
        ): Flow<List<DictionarySearchResult>> = flowOf(emptyList())
        override suspend fun deleteDictionary(dictionaryId: Long) = Unit
        override suspend fun deleteDictionaryByCode(code: String) = Unit
        override suspend fun optimizeFtsIndex() = Unit
    }
}
