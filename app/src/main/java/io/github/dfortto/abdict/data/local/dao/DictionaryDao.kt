// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import kotlinx.coroutines.flow.Flow

@Dao
interface DictionaryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDictionary(dictionary: DictionaryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<DictionaryEntryEntity>)

    /**
     * Insere um lote (ex.: 1.000 registros) dentro de uma única transação atômica do SQLite,
     * atualizando a tabela principal e os triggers da tabela virtual FTS5 sem estourar a RAM.
     */
    @Transaction
    suspend fun insertEntriesBatchTransaction(entries: List<DictionaryEntryEntity>) {
        insertEntries(entries)
    }

    @Query("UPDATE dictionaries SET entry_count = :count WHERE id = :dictionaryId")
    suspend fun updateDictionaryEntryCount(dictionaryId: Long, count: Int)

    @Query("SELECT MAX(display_order) FROM dictionaries")
    suspend fun getMaxDisplayOrder(): Int?

    @Query("UPDATE dictionaries SET display_order = :displayOrder WHERE id = :dictionaryId")
    suspend fun updateDictionaryDisplayOrder(dictionaryId: Long, displayOrder: Int)

    @Query("UPDATE dictionaries SET is_enabled = :isEnabled WHERE id = :dictionaryId")
    suspend fun updateDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean)

    /**
     * Persiste a nova ordenação personalizada dos dicionários em uma única transação atômica.
     */
    @Transaction
    suspend fun updateDictionaryOrders(orderedDictionaryIds: List<Long>) {
        orderedDictionaryIds.forEachIndexed { index, dictionaryId ->
            updateDictionaryDisplayOrder(dictionaryId = dictionaryId, displayOrder = index)
        }
    }

    @Query("SELECT * FROM dictionaries ORDER BY display_order ASC, id ASC")
    fun observeDictionaries(): Flow<List<DictionaryEntity>>

    @Query("SELECT * FROM dictionaries WHERE code = :code LIMIT 1")
    suspend fun findDictionaryByCode(code: String): DictionaryEntity?

    @Query("SELECT COUNT(*) FROM dictionary_entries")
    suspend fun countAllEntries(): Long

    @Query(
        """
        SELECT
            e.id AS id,
            e.dictionary_id AS dictionary_id,
            d.title AS dictionary_title,
            d.display_order AS dictionary_display_order,
            e.headword AS headword,
            e.phonetic AS phonetic,
            e.part_of_speech AS part_of_speech,
            e.definition AS definition,
            e.definition_html AS definition_html,
            e.examples AS examples,
            e.synonyms AS synonyms,
            e.etymology AS etymology,
            snippet(dictionary_entries_fts, 1, '[', ']', '…', 18) AS matched_snippet,
            bm25(dictionary_entries_fts, 10.0, 2.0, 1.0, 3.0) AS relevance_score
        FROM dictionary_entries_fts
        JOIN dictionary_entries AS e ON dictionary_entries_fts.rowid = e.id
        JOIN dictionaries AS d ON e.dictionary_id = d.id
        WHERE dictionary_entries_fts MATCH :ftsQuery
          AND d.is_enabled = 1
          AND (:dictionaryId IS NULL OR e.dictionary_id = :dictionaryId)
        ORDER BY
            CASE WHEN e.headword COLLATE NOCASE = :exactTerm THEN 0 ELSE 1 END ASC,
            d.display_order ASC,
            d.id ASC,
            relevance_score ASC,
            e.headword COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    fun searchEntriesFts(
        ftsQuery: String,
        exactTerm: String = "",
        dictionaryId: Long? = null,
        limit: Int = 100
    ): Flow<List<DictionarySearchResult>>

    @Query(
        """
        SELECT
            e.id AS id,
            e.dictionary_id AS dictionary_id,
            d.title AS dictionary_title,
            d.display_order AS dictionary_display_order,
            e.headword AS headword,
            e.phonetic AS phonetic,
            e.part_of_speech AS part_of_speech,
            e.definition AS definition,
            e.definition_html AS definition_html,
            e.examples AS examples,
            e.synonyms AS synonyms,
            e.etymology AS etymology,
            snippet(dictionary_entries_fts, 1, '[', ']', '…', 22) AS matched_snippet,
            bm25(dictionary_entries_fts, 10.0, 2.0, 1.0, 3.0) AS relevance_score
        FROM dictionary_entries_fts
        JOIN dictionary_entries AS e ON dictionary_entries_fts.rowid = e.id
        JOIN dictionaries AS d ON e.dictionary_id = d.id
        WHERE dictionary_entries_fts MATCH :ftsQuery
          AND d.is_enabled = 1
          AND (:dictionaryId IS NULL OR e.dictionary_id = :dictionaryId)
        ORDER BY
            CASE WHEN e.headword COLLATE NOCASE = :exactTerm THEN 0 ELSE 1 END ASC,
            d.display_order ASC,
            d.id ASC,
            relevance_score ASC,
            e.headword COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun lookupPopupEntriesFts(
        ftsQuery: String,
        exactTerm: String,
        dictionaryId: Long? = null,
        limit: Int = 20
    ): List<DictionarySearchResult>

    @Query(
        """
        SELECT
            e.id AS id,
            e.dictionary_id AS dictionary_id,
            d.title AS dictionary_title,
            d.display_order AS dictionary_display_order,
            e.headword AS headword,
            e.phonetic AS phonetic,
            e.part_of_speech AS part_of_speech,
            e.definition AS definition,
            e.definition_html AS definition_html,
            e.examples AS examples,
            e.synonyms AS synonyms,
            e.etymology AS etymology,
            NULL AS matched_snippet,
            0.0 AS relevance_score
        FROM dictionary_entries AS e
        JOIN dictionaries AS d ON e.dictionary_id = d.id
        WHERE d.is_enabled = 1
          AND (:dictionaryId IS NULL OR e.dictionary_id = :dictionaryId)
        ORDER BY d.display_order ASC, d.id ASC, e.headword COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    fun observeRecentOrAlphabeticalEntries(
        dictionaryId: Long? = null,
        limit: Int = 100
    ): Flow<List<DictionarySearchResult>>

    @Query("DELETE FROM dictionaries WHERE id = :dictionaryId")
    suspend fun deleteDictionary(dictionaryId: Long)

    @Query("DELETE FROM dictionaries WHERE code = :code")
    suspend fun deleteDictionaryByCode(code: String)

    @Query("INSERT INTO dictionary_entries_fts(dictionary_entries_fts) VALUES('optimize')")
    suspend fun optimizeFtsIndex()

    @Transaction
    suspend fun replaceDictionaryWithEntries(
        dictionary: DictionaryEntity,
        entries: List<DictionaryEntryEntity>
    ): Long {
        val dictId = insertDictionary(dictionary.copy(entryCount = entries.size))
        val mapped = entries.map { it.copy(dictionaryId = dictId) }
        insertEntries(mapped)
        return dictId
    }
}
