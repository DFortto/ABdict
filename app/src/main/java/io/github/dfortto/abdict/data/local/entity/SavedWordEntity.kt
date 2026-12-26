// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * Representa uma palavra favoritada ("Palavra Salva") pelo usuário, armazenando o termo,
 * o dicionário de origem, um resumo/definição e o instante em que foi salva.
 */
@Entity(
    tableName = "saved_words",
    indices = [
        Index(value = ["word", "dictionary_id"], unique = true),
        Index(value = ["saved_at"])
    ]
)
data class SavedWordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val word: String,
    @ColumnInfo(name = "dictionary_id", defaultValue = "0")
    val dictionaryId: Long = 0L,
    @ColumnInfo(name = "dictionary_title")
    val dictionaryTitle: String,
    val phonetic: String? = null,
    @ColumnInfo(name = "part_of_speech")
    val partOfSpeech: String? = null,
    @ColumnInfo(name = "definition_summary")
    val definitionSummary: String,
    @ColumnInfo(name = "saved_at")
    val savedAtEpochMillis: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "highlight_color", defaultValue = "NONE")
    val highlightColor: String = HighlightColor.NONE.name
) {
    val resolvedHighlightColor: HighlightColor
        get() = HighlightColor.fromStorage(highlightColor)
}
