// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.entity

import androidx.room3.Entity
import androidx.room3.Fts5
import androidx.room3.FtsOptions

/**
 * Tabela virtual FTS5 vinculada como External Content Table a [DictionaryEntryEntity].
 *
 * - O Room gera automaticamente triggers de sincronização (INSERT, UPDATE, DELETE) entre
 *   `dictionary_entries` e `dictionary_entries_fts`, evitando duplicar os textos em disco.
 * - O tokenizador `unicode61` com `remove_diacritics 2` permite buscas insensíveis a acentos
 *   e maiúsculas/minúsculas (ex.: buscar "acao" encontra "ação").
 */
@Entity(tableName = "dictionary_entries_fts")
@Fts5(
    contentEntity = DictionaryEntryEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    tokenizerArgs = ["remove_diacritics 2"]
)
data class DictionaryEntryFtsEntity(
    val headword: String,
    val definition: String,
    val examples: String?,
    val synonyms: String?
)
