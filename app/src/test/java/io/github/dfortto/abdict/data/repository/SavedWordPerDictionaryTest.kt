// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.repository

import androidx.lifecycle.viewModelScope
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import io.github.dfortto.abdict.data.export.SavedWordsCsvExporter
import io.github.dfortto.abdict.data.local.AppDatabase
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import io.github.dfortto.abdict.ui.DictionaryViewModel
import io.github.dfortto.abdict.ui.PopupSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SavedWordPerDictionaryTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val createdViewModels = mutableListOf<DictionaryViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        Dispatchers.resetMain()
    }

    private fun entry(
        id: Long,
        dictionaryId: Long,
        dictionaryTitle: String,
        headword: String,
        definition: String
    ) = DictionarySearchResult(
        id = id,
        dictionaryId = dictionaryId,
        dictionaryTitle = dictionaryTitle,
        headword = headword,
        phonetic = null,
        partOfSpeech = "noun",
        definition = definition,
        definitionHtml = null,
        examples = null,
        synonyms = null,
        etymology = null,
        matchedSnippet = null,
        relevanceScore = -1.0
    )

    @Test
    fun `favoriting arrangement in English-Portuguese does not mark or save English-Spanish`() = runTest {
        val dao = InMemoryPerDictionarySavedWordDao()
        val repository = DictionaryRepository(
            database = null,
            dao = StubDictionaryDao(),
            savedWordDao = dao,
            parserRegistry = DictionaryParserRegistry()
        )
        val ptEntry = entry(
            id = 1L,
            dictionaryId = 10L,
            dictionaryTitle = "English → Portuguese",
            headword = "arrangement",
            definition = "arranjo, acordo, combinação"
        )
        val esEntry = entry(
            id = 2L,
            dictionaryId = 20L,
            dictionaryTitle = "English → Spanish",
            headword = "arrangement",
            definition = "arreglo, acuerdo, disposición"
        )

        repository.toggleSavedWord(ptEntry)

        assertTrue(repository.observeIsWordSaved("arrangement", 10L).first())
        assertFalse(repository.observeIsWordSaved("arrangement", 20L).first())

        val saved = repository.observeAllSavedWords().first()
        assertEquals(1, saved.size)
        assertEquals(10L, saved.single().dictionaryId)
        assertEquals("English → Portuguese", saved.single().dictionaryTitle)
        assertEquals("arranjo, acordo, combinação", saved.single().definitionSummary)

        val keys = saved.mapTo(hashSetOf()) { DictionaryViewModel.savedKey(it.word, it.dictionaryId) }
        assertTrue(DictionaryViewModel.savedKey(ptEntry.headword, ptEntry.dictionaryId) in keys)
        assertFalse(DictionaryViewModel.savedKey(esEntry.headword, esEntry.dictionaryId) in keys)
    }

    @Test
    fun `favoriting same word in two distinct dictionaries creates two independent saved records`() = runTest {
        val dao = InMemoryPerDictionarySavedWordDao()
        val repository = DictionaryRepository(
            database = null,
            dao = StubDictionaryDao(),
            savedWordDao = dao,
            parserRegistry = DictionaryParserRegistry()
        )
        val ptEntry = entry(
            id = 1L,
            dictionaryId = 10L,
            dictionaryTitle = "English → Portuguese",
            headword = "arrangement",
            definition = "arranjo, acordo"
        )
        val esEntry = entry(
            id = 2L,
            dictionaryId = 20L,
            dictionaryTitle = "English → Spanish",
            headword = "arrangement",
            definition = "arreglo, acuerdo"
        )

        repository.toggleSavedWord(ptEntry)
        repository.toggleSavedWord(esEntry)

        val saved = repository.observeAllSavedWords().first()
        assertEquals(2, saved.size)

        val ptSaved = saved.first { it.dictionaryId == 10L }
        val esSaved = saved.first { it.dictionaryId == 20L }
        assertEquals("English → Portuguese", ptSaved.dictionaryTitle)
        assertEquals("arranjo, acordo", ptSaved.definitionSummary)
        assertEquals("English → Spanish", esSaved.dictionaryTitle)
        assertEquals("arreglo, acuerdo", esSaved.definitionSummary)

        // Exportação CSV preserva cada registro independente com sua própria definição
        val csv = SavedWordsCsvExporter.buildCsvContent(saved)
        assertTrue(csv.contains("arranjo, acordo"))
        assertTrue(csv.contains("arreglo, acuerdo"))
    }

    @Test
    fun `unfavoriting in one dictionary removes only that dictionaryId record`() = runTest {
        val dao = InMemoryPerDictionarySavedWordDao()
        val repository = DictionaryRepository(
            database = null,
            dao = StubDictionaryDao(),
            savedWordDao = dao,
            parserRegistry = DictionaryParserRegistry()
        )
        val ptEntry = entry(1L, 10L, "English → Portuguese", "arrangement", "arranjo")
        val esEntry = entry(2L, 20L, "English → Spanish", "arrangement", "arreglo")

        repository.toggleSavedWord(ptEntry)
        repository.toggleSavedWord(esEntry)
        assertEquals(2, repository.observeAllSavedWords().first().size)

        // Desfavorita apenas em English → Portuguese
        repository.toggleSavedWord(ptEntry)

        assertFalse(repository.observeIsWordSaved("arrangement", 10L).first())
        assertTrue(repository.observeIsWordSaved("arrangement", 20L).first())
        val remaining = repository.observeAllSavedWords().first()
        assertEquals(1, remaining.size)
        assertEquals(20L, remaining.single().dictionaryId)
        assertEquals("English → Spanish", remaining.single().dictionaryTitle)
        assertEquals("arreglo", remaining.single().definitionSummary)
    }

    @Test
    fun `reopening a saved word shows strictly that saved dictionary entry without mixing others`() = runTest {
        val dao = InMemoryPerDictionarySavedWordDao()
        val repository = DictionaryRepository(
            database = null,
            dao = StubDictionaryDao(),
            savedWordDao = dao,
            parserRegistry = DictionaryParserRegistry()
        )
        val vm = DictionaryViewModel(repository = repository).also(createdViewModels::add)

        val savedPt = SavedWordEntity(
            id = 5L,
            word = "arrangement",
            dictionaryId = 10L,
            dictionaryTitle = "English → Portuguese",
            partOfSpeech = "noun",
            definitionSummary = "arranjo, acordo"
        )

        vm.onReopenSavedWord(savedPt)

        assertEquals(PopupSection.SEARCH, vm.activeSection.value)
        val state = vm.searchUiState.first { it.query == "arrangement" && it.results.isNotEmpty() }
        assertEquals(1, state.results.size)
        assertEquals(10L, state.results.single().dictionaryId)
        assertEquals("English → Portuguese", state.results.single().dictionaryTitle)
        assertEquals("arranjo, acordo", state.results.single().definition)
    }

    @Test
    fun `MIGRATION_6_7 recreates saved_words with dictionary_id and unique composite index`() = runTest {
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

        AppDatabase.MIGRATION_6_7.migrate(recordingConnection)

        val combined = executedSql.joinToString("\n")
        assertTrue(combined.contains("CREATE TABLE IF NOT EXISTS `saved_words_new`"))
        assertTrue(combined.contains("`dictionary_id` INTEGER NOT NULL DEFAULT 0"))
        assertTrue(combined.contains("FROM `dictionaries` AS d WHERE d.`title` = sw.`dictionary_title`"))
        assertTrue(combined.contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_saved_words_word_dictionary_id` ON `saved_words` (`word`, `dictionary_id`)"))
        assertTrue(combined.contains("CREATE INDEX IF NOT EXISTS `index_saved_words_saved_at` ON `saved_words` (`saved_at`)"))
    }

    private class InMemoryPerDictionarySavedWordDao : SavedWordDao {
        private var nextId = 1L
        private val items = MutableStateFlow<List<SavedWordEntity>>(emptyList())

        override suspend fun insertSavedWord(savedWord: SavedWordEntity): Long {
            val existing = items.value.firstOrNull {
                it.word.equals(savedWord.word, ignoreCase = true) &&
                    it.dictionaryId == savedWord.dictionaryId
            }
            val assignedId = when {
                savedWord.id > 0L -> savedWord.id
                existing != null -> existing.id
                else -> nextId++
            }
            val stored = savedWord.copy(id = assignedId)
            items.value = items.value.filterNot {
                it.id == assignedId ||
                    (it.word.equals(savedWord.word, ignoreCase = true) && it.dictionaryId == savedWord.dictionaryId)
            } + stored
            return assignedId
        }

        override suspend fun deleteById(id: Long) {
            items.value = items.value.filterNot { it.id == id }
        }

        override suspend fun updateHighlightColor(id: Long, highlightColor: String) {
            items.value = items.value.map { if (it.id == id) it.copy(highlightColor = highlightColor) else it }
        }

        override suspend fun getMostRecentHighlightColor(): String? =
            items.value.maxWithOrNull(compareBy<SavedWordEntity>({ it.savedAtEpochMillis }, { it.id }))?.highlightColor

        override suspend fun deleteByWordAndDictionary(word: String, dictionaryId: Long) {
            items.value = items.value.filterNot {
                it.word.equals(word, ignoreCase = true) && it.dictionaryId == dictionaryId
            }
        }

        override fun observeIsWordSaved(word: String, dictionaryId: Long): Flow<Boolean> =
            items.map { list ->
                list.any { it.word.equals(word, ignoreCase = true) && it.dictionaryId == dictionaryId }
            }

        override suspend fun isWordSavedOnce(word: String, dictionaryId: Long): Boolean =
            items.value.any { it.word.equals(word, ignoreCase = true) && it.dictionaryId == dictionaryId }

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
