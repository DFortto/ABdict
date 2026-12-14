// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedWordDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedWord(savedWord: SavedWordEntity): Long

    @Query("DELETE FROM saved_words WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE saved_words SET highlight_color = :highlightColor WHERE id = :id")
    suspend fun updateHighlightColor(id: Long, highlightColor: String)

    @Query("SELECT highlight_color FROM saved_words ORDER BY saved_at DESC, id DESC LIMIT 1")
    suspend fun getMostRecentHighlightColor(): String?

    @Query(
        """
        DELETE FROM saved_words
        WHERE word = :word COLLATE NOCASE
          AND dictionary_title = :dictionaryTitle
        """
    )
    suspend fun deleteByWordAndDictionary(word: String, dictionaryTitle: String)

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM saved_words
            WHERE word = :word COLLATE NOCASE
              AND dictionary_title = :dictionaryTitle
        )
        """
    )
    fun observeIsWordSaved(word: String, dictionaryTitle: String): Flow<Boolean>

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM saved_words
            WHERE word = :word COLLATE NOCASE
              AND dictionary_title = :dictionaryTitle
        )
        """
    )
    suspend fun isWordSavedOnce(word: String, dictionaryTitle: String): Boolean

    @Query("SELECT * FROM saved_words ORDER BY saved_at DESC")
    fun observeAllSavedWords(): Flow<List<SavedWordEntity>>

    @Query(
        """
        SELECT * FROM saved_words
        WHERE word LIKE '%' || :query || '%' COLLATE NOCASE
           OR definition_summary LIKE '%' || :query || '%' COLLATE NOCASE
           OR dictionary_title LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY saved_at DESC
        """
    )
    fun observeFilteredSavedWords(query: String): Flow<List<SavedWordEntity>>
}
