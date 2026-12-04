// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * Entidade principal de conteúdo que armazena cada verbete (headword + definição e metadados).
 * O campo [id] (INTEGER PRIMARY KEY) atua nativamente como alias do `rowid` no SQLite,
 * permitindo sincronização direta sem duplicação de texto com [DictionaryEntryFtsEntity].
 */
@Entity(
    tableName = "dictionary_entries",
    foreignKeys = [
        ForeignKey(
            entity = DictionaryEntity::class,
            parentColumns = ["id"],
            childColumns = ["dictionary_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["dictionary_id"]),
        Index(value = ["headword"])
    ]
)
data class DictionaryEntryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "dictionary_id")
    val dictionaryId: Long,
    val headword: String,
    val phonetic: String? = null,
    @ColumnInfo(name = "part_of_speech")
    val partOfSpeech: String? = null,
    val definition: String,
    @ColumnInfo(name = "definition_html")
    val definitionHtml: String? = null,
    val examples: String? = null,
    val synonyms: String? = null,
    val etymology: String? = null
)
