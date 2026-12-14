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
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import io.github.dfortto.abdict.ui.DictionaryViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class DictionaryOrderingTest {

    private class InMemoryOrderingDao : DictionaryDao {
        private val dictionaries = MutableStateFlow<List<DictionaryEntity>>(emptyList())
        private var nextId = 1L

        override suspend fun insertDictionary(dictionary: DictionaryEntity): Long {
            val id = if (dictionary.id == 0L) nextId++ else dictionary.id
            val stored = dictionary.copy(id = id)
            dictionaries.value = dictionaries.value.filterNot { it.id == id } + stored
            return id
        }

        override suspend fun insertEntries(entries: List<DictionaryEntryEntity>) = Unit

        override suspend fun updateDictionaryEntryCount(dictionaryId: Long, count: Int) {
            dictionaries.value = dictionaries.value.map {
                if (it.id == dictionaryId) it.copy(entryCount = count) else it
            }
        }

        override suspend fun getMaxDisplayOrder(): Int? =
            dictionaries.value.maxOfOrNull { it.displayOrder }

        override suspend fun updateDictionaryDisplayOrder(dictionaryId: Long, displayOrder: Int) {
            dictionaries.value = dictionaries.value.map {
                if (it.id == dictionaryId) it.copy(displayOrder = displayOrder) else it
            }
        }

        override suspend fun updateDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean) {
            dictionaries.value = dictionaries.value.map {
                if (it.id == dictionaryId) it.copy(isEnabled = isEnabled) else it
            }
        }

        override fun observeDictionaries(): Flow<List<DictionaryEntity>> =
            dictionaries.map { list -> list.sortedWith(compareBy<DictionaryEntity>({ it.displayOrder }, { it.id })) }

        override suspend fun findDictionaryByCode(code: String): DictionaryEntity? =
            dictionaries.value.firstOrNull { it.code == code }

        override suspend fun countAllEntries(): Long = dictionaries.value.sumOf { it.entryCount.toLong() }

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

        override suspend fun deleteDictionary(dictionaryId: Long) {
            dictionaries.value = dictionaries.value.filterNot { it.id == dictionaryId }
        }

        override suspend fun deleteDictionaryByCode(code: String) {
            dictionaries.value = dictionaries.value.filterNot { it.code == code }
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

    private fun buildRepository(dao: DictionaryDao): DictionaryRepository {
        val tmp = File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        return DictionaryRepository(
            database = null,
            dao = dao,
            savedWordDao = NoOpSavedWordDao(),
            parserRegistry = DictionaryParserRegistry(
                parsers = DictionaryParserRegistry.defaultParsers(cacheRootProvider = { tmp })
            ),
            cacheRootProvider = { tmp }
        )
    }

    @Test
    fun `importing dictionaries appends displayOrder sequentially and updateDictionaryOrder persists new order`() = runTest {
        val dao = InMemoryOrderingDao()
        val repo = buildRepository(dao)

        val dictA = "#code=dict_a\n#title=Alpha\n#source_lang=en\n#target_lang=en\nbank\tA financial institution\n"
        val dictB = "#code=dict_b\n#title=Beta\n#source_lang=en\n#target_lang=pt\nbank\tBanco financeiro\n"
        val dictC = "#code=dict_c\n#title=Gamma\n#source_lang=en\n#target_lang=es\nbank\tInstitución bancaria\n"

        repo.importDictionary("a.tsv", DictionaryInputSource { ByteArrayInputStream(dictA.toByteArray()) }).toList()
        repo.importDictionary("b.tsv", DictionaryInputSource { ByteArrayInputStream(dictB.toByteArray()) }).toList()
        repo.importDictionary("c.tsv", DictionaryInputSource { ByteArrayInputStream(dictC.toByteArray()) }).toList()

        val initial = repo.observeDictionaries().first()
        assertEquals(listOf("Alpha", "Beta", "Gamma"), initial.map { it.title })
        assertEquals(listOf(0, 1, 2), initial.map { it.displayOrder })

        val idA = initial[0].id
        val idB = initial[1].id
        val idC = initial[2].id

        // Move Gamma to 1st, Alpha to 2nd, Beta to 3rd
        repo.updateDictionaryOrder(listOf(idC, idA, idB))

        val reordered = repo.observeDictionaries().first()
        assertEquals(listOf("Gamma", "Alpha", "Beta"), reordered.map { it.title })
        assertEquals(listOf(0, 1, 2), reordered.map { it.displayOrder })
    }

    @Test
    fun `search results strictly follow user displayOrder ASC and reorder live when priority changes`() {
        val results = listOf(
            DictionarySearchResult(
                id = 1L,
                dictionaryId = 10L,
                dictionaryTitle = "WordNet EN",
                dictionaryDisplayOrder = 0,
                headword = "bank",
                phonetic = null,
                partOfSpeech = "noun",
                definition = "financial institution",
                examples = null,
                synonyms = null,
                etymology = null,
                matchedSnippet = null,
                relevanceScore = -12.0
            ),
            DictionarySearchResult(
                id = 2L,
                dictionaryId = 20L,
                dictionaryTitle = "Babylon EN-PT",
                dictionaryDisplayOrder = 1,
                headword = "bank",
                phonetic = null,
                partOfSpeech = "subst.",
                definition = "banco financeiro",
                examples = null,
                synonyms = null,
                etymology = null,
                matchedSnippet = null,
                relevanceScore = -4.0
            ),
            DictionarySearchResult(
                id = 3L,
                dictionaryId = 30L,
                dictionaryTitle = "Oxford Learner",
                dictionaryDisplayOrder = 2,
                headword = "bank",
                phonetic = null,
                partOfSpeech = "noun",
                definition = "an organization that provides financial services",
                examples = null,
                synonyms = null,
                etymology = null,
                matchedSnippet = null,
                relevanceScore = -8.0
            )
        )

        // User drags Oxford (30) -> 1st, Babylon (20) -> 2nd, WordNet (10) -> 3rd
        val reordered = DictionaryViewModel.sortSearchResultsByDictionaryPriority(
            results = results,
            exactTerm = "bank",
            dictionaryOrderById = mapOf(30L to 0, 20L to 1, 10L to 2)
        )

        assertEquals(
            listOf("Oxford Learner", "Babylon EN-PT", "WordNet EN"),
            reordered.map { it.dictionaryTitle }
        )
    }

    @Test
    fun `MIGRATION_3_4 adds display_order column and initializes sequential order without dropping data`() = runTest {
        val executedSql = mutableListOf<String>()
        val recordingConnection = object : SQLiteConnection {
            override fun prepare(sql: String): SQLiteStatement {
                executedSql += sql.trim()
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

        AppDatabase.MIGRATION_3_4.migrate(recordingConnection)

        assertEquals(2, executedSql.size)
        assertEquals(
            "ALTER TABLE dictionaries ADD COLUMN display_order INTEGER NOT NULL DEFAULT 0",
            executedSql[0]
        )
        assertTrue(executedSql[1].startsWith("UPDATE dictionaries"))
        assertTrue(executedSql[1].contains("SET display_order ="))
    }

    @Test
    fun `re-importing built-in dictionary preserves its existing custom displayOrder`() = runTest {
        val dao = InMemoryOrderingDao()
        val repo = buildRepository(dao)

        val builtIn = "#code=oewn_2025_en\n#title=WordNet\n#source_lang=en\n#target_lang=en\nword\tdef\n"
        val userDict = "#code=user_pt\n#title=User PT\n#source_lang=en\n#target_lang=pt\nword\tdef pt\n"

        repo.importDictionary("oewn.tsv", DictionaryInputSource { ByteArrayInputStream(builtIn.toByteArray()) }).toList()
        repo.importDictionary("user.tsv", DictionaryInputSource { ByteArrayInputStream(userDict.toByteArray()) }).toList()

        val initial = repo.observeDictionaries().first()
        val builtInId = initial.first { it.code == "oewn_2025_en" }.id
        val userId = initial.first { it.code == "user_pt" }.id

        // User moves User PT to #1 and WordNet to #2 (displayOrder = 1)
        repo.updateDictionaryOrder(listOf(userId, builtInId))

        // Re-importing built-in with replaceExistingByCode = true keeps displayOrder = 1
        repo.importDictionary(
            fileName = "oewn.tsv",
            source = DictionaryInputSource { ByteArrayInputStream(builtIn.toByteArray()) },
            replaceExistingByCode = true
        ).toList()

        val afterReimport = repo.observeDictionaries().first()
        assertEquals(listOf("User PT", "WordNet"), afterReimport.map { it.title })
        assertEquals(listOf(0, 1), afterReimport.map { it.displayOrder })
    }
}
