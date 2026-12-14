// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.model

import androidx.room3.ColumnInfo

/**
 * Projeção otimizada retornada pelas consultas FTS5, incluindo o trecho destacado (`snippet`)
 * e o score de relevância (`bm25`).
 */
data class DictionarySearchResult(
    val id: Long,
    @ColumnInfo(name = "dictionary_id")
    val dictionaryId: Long,
    @ColumnInfo(name = "dictionary_title")
    val dictionaryTitle: String,
    @ColumnInfo(name = "dictionary_display_order")
    val dictionaryDisplayOrder: Int = 0,
    val headword: String,
    val phonetic: String?,
    @ColumnInfo(name = "part_of_speech")
    val partOfSpeech: String?,
    val definition: String,
    @ColumnInfo(name = "definition_html")
    val definitionHtml: String? = null,
    val examples: String?,
    val synonyms: String?,
    val etymology: String?,
    @ColumnInfo(name = "matched_snippet")
    val matchedSnippet: String?,
    @ColumnInfo(name = "relevance_score")
    val relevanceScore: Double
)
