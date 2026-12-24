// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.repository

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import io.github.dfortto.abdict.data.local.AppDatabase
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import io.github.dfortto.abdict.ui.DictionaryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DictionaryToggleEnabledTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `MIGRATION_5_6 adds is_enabled column with default 1 without dropping data`() = runTest {
        val executedSql = mutableListOf<String>()
        val connection = object : SQLiteConnection {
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

        AppDatabase.MIGRATION_5_6.migrate(connection)

        assertEquals(1, executedSql.size)
        val sql = executedSql.single()
        assertTrue(sql.contains("ALTER TABLE dictionaries", ignoreCase = true))
        assertTrue(sql.contains("ADD COLUMN is_enabled INTEGER NOT NULL DEFAULT 1", ignoreCase = true))
    }

    @Test
    fun `disabling a dictionary excludes it from search results and resets selected chip`() = runTest {
        val dao = ToggleableDictionaryDao()
        val dictAId = dao.insertDictionary(
            DictionaryEntity(
                code = "oewn",
                title = "Open English WordNet",
                sourceLanguage = "en",
                targetLanguage = "en",
                displayOrder = 0,
                isEnabled = true
            )
        )
        val dictBId = dao.insertDictionary(
            DictionaryEntity(
                code = "freedict_eng_por",
                title = "English → Portuguese",
                sourceLanguage = "eng",
                targetLanguage = "por",
                displayOrder = 1,
                isEnabled = true
            )
        )
        dao.insertEntries(
            listOf(
                DictionaryEntryEntity(id = 1L, dictionaryId = dictAId, headword = "book", definition = "A written work."),
                DictionaryEntryEntity(id = 2L, dictionaryId = dictBId, headword = "book", definition = "livro")
            )
        )

        val repository = DictionaryRepository(
            database = null,
            dao = dao,
            savedWordDao = NoOpSavedWordDao(),
            parserRegistry = DictionaryParserRegistry()
        )
        val viewModel = DictionaryViewModel(repository = repository)

        // Seleciona o dicionário B no chip de filtro e desabilita B
        viewModel.onSelectDictionary(dictBId)
        assertEquals(dictBId, viewModel.selectedDictionaryId.value)

        viewModel.onToggleDictionaryEnabled(dictBId, isEnabled = false)

        // Chip selecionado deve resetar para null ("All") e o dicionário B deve ficar isEnabled = false
        assertNull(viewModel.selectedDictionaryId.value)
        val allDicts = repository.observeDictionaries().first { list ->
            list.firstOrNull { it.id == dictBId }?.isEnabled == false
        }
        assertTrue(allDicts.first { it.id == dictAId }.isEnabled)
        assertFalse(allDicts.first { it.id == dictBId }.isEnabled)

        // Busca deve retornar apenas o dicionário A habilitado
        val afterDisable = repository.searchEntries("book").first()
        assertEquals(listOf(dictAId), afterDisable.map { it.dictionaryId })

        // Reabilitar o dicionário B volta a incluí-lo na busca respeitando displayOrder
        repository.setDictionaryEnabled(dictBId, isEnabled = true)
        val afterReenable = repository.searchEntries("book").first()
        assertEquals(listOf(dictAId, dictBId), afterReenable.map { it.dictionaryId })
    }

    private class ToggleableDictionaryDao : DictionaryDao {
        private var nextDictId = 1L
        private val dicts = MutableStateFlow<List<DictionaryEntity>>(emptyList())
        private val entries = mutableListOf<DictionaryEntryEntity>()

        override suspend fun insertDictionary(dictionary: DictionaryEntity): Long {
            val id = if (dictionary.id > 0L) dictionary.id else nextDictId++
            dicts.value = dicts.value.filterNot { it.id == id } + dictionary.copy(id = id)
            return id
        }

        override suspend fun insertEntries(entries: List<DictionaryEntryEntity>) {
            this.entries.addAll(entries)
        }

        override suspend fun updateDictionaryEntryCount(dictionaryId: Long, count: Int) = Unit

        override suspend fun getMaxDisplayOrder(): Int? = dicts.value.maxOfOrNull { it.displayOrder }

        override suspend fun updateDictionaryDisplayOrder(dictionaryId: Long, displayOrder: Int) {
            dicts.value = dicts.value.map {
                if (it.id == dictionaryId) it.copy(displayOrder = displayOrder) else it
            }
        }

        override suspend fun updateDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean) {
            dicts.value = dicts.value.map {
                if (it.id == dictionaryId) it.copy(isEnabled = isEnabled) else it
            }
        }

        override fun observeDictionaries(): Flow<List<DictionaryEntity>> =
            dicts.map { list -> list.sortedWith(compareBy({ it.displayOrder }, { it.id })) }

        override suspend fun findDictionaryByCode(code: String): DictionaryEntity? =
            dicts.value.firstOrNull { it.code == code }

        override suspend fun countAllEntries(): Long = entries.size.toLong()

        private fun buildResults(term: String, dictionaryId: Long?): List<DictionarySearchResult> {
            val enabledById = dicts.value.filter { it.isEnabled }.associateBy { it.id }
            return entries.mapNotNull { entry ->
                val dict = enabledById[entry.dictionaryId] ?: return@mapNotNull null
                if (dictionaryId != null && entry.dictionaryId != dictionaryId) return@mapNotNull null
                if (term.isNotBlank() && !entry.headword.contains(term, ignoreCase = true)) return@mapNotNull null
                DictionarySearchResult(
                    id = entry.id,
                    dictionaryId = entry.dictionaryId,
                    dictionaryTitle = dict.title,
                    dictionaryDisplayOrder = dict.displayOrder,
                    headword = entry.headword,
                    phonetic = entry.phonetic,
                    partOfSpeech = entry.partOfSpeech,
                    definition = entry.definition,
                    definitionHtml = entry.definitionHtml,
                    examples = entry.examples,
                    synonyms = entry.synonyms,
                    etymology = entry.etymology,
                    matchedSnippet = null,
                    relevanceScore = -1.0
                )
            }.sortedWith(compareBy({ it.dictionaryDisplayOrder }, { it.dictionaryId }))
        }

        override fun searchEntriesFts(
            ftsQuery: String,
            exactTerm: String,
            dictionaryId: Long?,
            limit: Int
        ): Flow<List<DictionarySearchResult>> =
            dicts.map { buildResults(exactTerm, dictionaryId).take(limit) }

        override suspend fun lookupPopupEntriesFts(
            ftsQuery: String,
            exactTerm: String,
            dictionaryId: Long?,
            limit: Int
        ): List<DictionarySearchResult> = buildResults(exactTerm, dictionaryId).take(limit)

        override fun observeRecentOrAlphabeticalEntries(
            dictionaryId: Long?,
            limit: Int
        ): Flow<List<DictionarySearchResult>> =
            dicts.map { buildResults("", dictionaryId).take(limit) }

        override suspend fun deleteDictionary(dictionaryId: Long) {
            dicts.value = dicts.value.filterNot { it.id == dictionaryId }
            entries.removeAll { it.dictionaryId == dictionaryId }
        }

        override suspend fun deleteDictionaryByCode(code: String) {
            val removedIds = dicts.value.filter { it.code == code }.map { it.id }.toSet()
            dicts.value = dicts.value.filterNot { it.code == code }
            entries.removeAll { it.dictionaryId in removedIds }
        }

        override suspend fun optimizeFtsIndex() = Unit
    }

    private class NoOpSavedWordDao : SavedWordDao {
        override suspend fun insertSavedWord(savedWord: SavedWordEntity): Long = 1L
        override suspend fun deleteById(id: Long) = Unit
        override suspend fun updateHighlightColor(id: Long, highlightColor: String) = Unit
        override suspend fun getMostRecentHighlightColor(): String? = null
        override suspend fun deleteByWordAndDictionary(word: String, dictionaryTitle: String) = Unit
        override fun observeIsWordSaved(word: String, dictionaryTitle: String): Flow<Boolean> = flowOf(false)
        override suspend fun isWordSavedOnce(word: String, dictionaryTitle: String): Boolean = false
        override fun observeAllSavedWords(): Flow<List<SavedWordEntity>> = flowOf(emptyList())
        override fun observeFilteredSavedWords(query: String): Flow<List<SavedWordEntity>> = flowOf(emptyList())
    }
}
