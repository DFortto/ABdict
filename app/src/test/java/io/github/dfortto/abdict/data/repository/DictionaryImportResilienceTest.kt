// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.repository

import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import java.io.ByteArrayOutputStream

class DictionaryImportResilienceTest {

    private class FakeDictionaryDao(
        private val failOnBatchNumber: Int? = null
    ) : DictionaryDao {
        val batchSizes = mutableListOf<Int>()
        val deletedDictionaryIds = mutableListOf<Long>()
        val deletedCodes = mutableListOf<String>()
        var optimizeCalls = 0
        var finalEntryCount = -1
        private var nextId = 1L

        override suspend fun insertDictionary(dictionary: DictionaryEntity): Long = nextId++

        override suspend fun insertEntries(entries: List<DictionaryEntryEntity>) = Unit

        override suspend fun insertEntriesBatchTransaction(entries: List<DictionaryEntryEntity>) {
            if (failOnBatchNumber != null && batchSizes.size + 1 == failOnBatchNumber) {
                throw IllegalStateException("simulated SQLite failure on batch $failOnBatchNumber")
            }
            batchSizes += entries.size
        }

        override suspend fun updateDictionaryEntryCount(dictionaryId: Long, count: Int) {
            finalEntryCount = count
        }

        override suspend fun getMaxDisplayOrder(): Int? = null

        override suspend fun updateDictionaryDisplayOrder(dictionaryId: Long, displayOrder: Int) = Unit
        override suspend fun updateDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean) = Unit

        override fun observeDictionaries(): Flow<List<DictionaryEntity>> = flowOf(emptyList())
        override suspend fun findDictionaryByCode(code: String): DictionaryEntity? = null
        override suspend fun countAllEntries(): Long = batchSizes.sum().toLong()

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
            deletedDictionaryIds += dictionaryId
        }

        override suspend fun deleteDictionaryByCode(code: String) {
            deletedCodes += code
        }

        override suspend fun optimizeFtsIndex() {
            optimizeCalls++
        }
    }

    private class FakeSavedWordDao : SavedWordDao {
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

    private fun repositoryWith(dao: DictionaryDao): DictionaryRepository {
        val tmp = File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        return DictionaryRepository(
            database = null,
            dao = dao,
            savedWordDao = FakeSavedWordDao(),
            parserRegistry = DictionaryParserRegistry(
                parsers = DictionaryParserRegistry.defaultParsers(cacheRootProvider = { tmp })
            ),
            cacheRootProvider = { tmp }
        )
    }

    private fun buildTsv(validRows: Int, withCorruptRows: Boolean): String = buildString {
        append("#code=resilience_test\n#title=Resilience Test\n#source_lang=en\n#target_lang=en\n")
        for (i in 1..validRows) {
            append("word$i\tdefinition number $i\t/w$i/\tnoun\texample $i\tsyn$i\n")
            if (withCorruptRows && i % 500 == 0) {
                append("only-one-column-without-tab\n")
                append("\tmissing headword definition\n")
                append("headword-with-empty-definition\t   \n")
            }
        }
    }

    @Test
    fun `import commits exact 1000-entry batches, skips corrupt rows and optimizes FTS once at the end`() = runTest {
        val dao = FakeDictionaryDao()
        val repo = repositoryWith(dao)
        val tsv = buildTsv(validRows = 2_500, withCorruptRows = true).toByteArray(Charsets.UTF_8)

        val progress = repo.importDictionary(
            fileName = "resilience.tsv",
            source = DictionaryInputSource { ByteArrayInputStream(tsv) },
            batchSize = 1_000,
            replaceExistingByCode = true
        ).toList()

        assertEquals(listOf(1_000, 1_000, 500), dao.batchSizes)
        assertEquals(2_500, dao.finalEntryCount)
        assertEquals(1, dao.optimizeCalls)
        assertTrue(dao.deletedCodes.contains("resilience_test"))
        assertTrue(dao.deletedDictionaryIds.isEmpty())
        val completed = progress.last() as ImportProgress.Completed
        assertEquals(2_500, completed.totalEntries)
    }

    @Test
    fun `gzip streamed TSV also imports with corrupt rows ignored`() = runTest {
        val dao = FakeDictionaryDao()
        val repo = repositoryWith(dao)
        val raw = buildTsv(validRows = 1_200, withCorruptRows = true).toByteArray(Charsets.UTF_8)
        val gz = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(raw) }
        }.toByteArray()

        repo.importDictionary(
            fileName = "resilience.tsv.gz",
            source = DictionaryInputSource { ByteArrayInputStream(gz) }
        ).toList()

        assertEquals(listOf(1_000, 200), dao.batchSizes)
        assertEquals(1, dao.optimizeCalls)
    }

    @Test
    fun `failure mid-import removes the partial dictionary and never optimizes FTS`() = runTest {
        val dao = FakeDictionaryDao(failOnBatchNumber = 2)
        val repo = repositoryWith(dao)
        val tsv = buildTsv(validRows = 3_000, withCorruptRows = false).toByteArray(Charsets.UTF_8)

        try {
            repo.importDictionary(
                fileName = "resilience.tsv",
                source = DictionaryInputSource { ByteArrayInputStream(tsv) },
                replaceExistingByCode = true
            ).toList()
            fail("Expected the simulated SQLite failure to propagate")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("simulated SQLite failure"))
        }

        assertEquals(listOf(1_000), dao.batchSizes)
        assertEquals(listOf(1L), dao.deletedDictionaryIds)
        assertEquals(0, dao.optimizeCalls)
        assertFalse(dao.finalEntryCount == 3_000)
    }
}
