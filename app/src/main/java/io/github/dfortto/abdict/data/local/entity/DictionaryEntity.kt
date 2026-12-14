// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * Representa um dicionário instalado no aplicativo (ex.: PT-BR -> EN, Dicionário Etimológico).
 */
@Entity(
    tableName = "dictionaries",
    indices = [
        Index(value = ["code"], unique = true)
    ]
)
data class DictionaryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val code: String,
    val title: String,
    @ColumnInfo(name = "source_lang")
    val sourceLanguage: String,
    @ColumnInfo(name = "target_lang")
    val targetLanguage: String,
    val version: String = "1.0",
    val author: String? = null,
    val description: String? = null,
    @ColumnInfo(name = "entry_count")
    val entryCount: Int = 0,
    @ColumnInfo(name = "display_order", defaultValue = "0")
    val displayOrder: Int = 0,
    @ColumnInfo(name = "is_enabled", defaultValue = "1")
    val isEnabled: Boolean = true,
    @ColumnInfo(name = "imported_at")
    val importedAtEpochMillis: Long = System.currentTimeMillis()
)
