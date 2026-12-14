// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.repository

import io.github.dfortto.abdict.data.SafeLog
import io.github.dfortto.abdict.data.local.AppDatabase
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.HighlightColor
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.fts.Fts5QuerySanitizer
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.data.parser.StarDictParser
import io.github.dfortto.abdict.data.parser.TarBz2StarDictExtractor
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryMetadata
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import io.github.dfortto.abdict.domain.parser.ParsedDictionaryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File

sealed interface ImportProgress {
    data object ReadingMetadata : ImportProgress
    data class ImportingBatch(
        val metadata: DictionaryMetadata,
        val importedEntries: Int
    ) : ImportProgress

    data object OptimizingFtsIndex : ImportProgress
    data class Completed(
        val dictionaryId: Long,
        val totalEntries: Int
    ) : ImportProgress
}

class DictionaryRepository(
    @Suppress("unused")
    private val database: AppDatabase?,
    private val dao: DictionaryDao,
    private val savedWordDao: SavedWordDao,
    private val parserRegistry: DictionaryParserRegistry,
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") }
) {
    private val tarBz2Extractor = TarBz2StarDictExtractor(cacheRootProvider)

    fun observeDictionaries(): Flow<List<DictionaryEntity>> = dao.observeDictionaries()

    suspend fun hasAnyEntries(): Boolean = withContext(Dispatchers.IO) {
        dao.countAllEntries() > 0L
    }

    suspend fun findDictionaryByCode(code: String): DictionaryEntity? = withContext(Dispatchers.IO) {
        dao.findDictionaryByCode(code)
    }

    suspend fun hasLegacyStarterDictionary(): Boolean = withContext(Dispatchers.IO) {
        LEGACY_STARTER_CODES.any { legacyCode ->
            dao.findDictionaryByCode(legacyCode) != null
        }
    }

    suspend fun deleteBuiltInDictionary() = withContext(Dispatchers.IO) {
        dao.deleteDictionaryByCode(BUILTIN_DICTIONARY_CODE)
    }

    suspend fun purgeLegacyStarterDictionaries(): Boolean = withContext(Dispatchers.IO) {
        var removedAny = false
        for (legacyCode in LEGACY_STARTER_CODES) {
            if (dao.findDictionaryByCode(legacyCode) != null) {
                dao.deleteDictionaryByCode(legacyCode)
                removedAny = true
            }
        }
        if (removedAny) {
            dao.optimizeFtsIndex()
        }
        removedAny
    }

    suspend fun deleteDictionary(dictionaryId: Long) = withContext(Dispatchers.IO) {
        dao.deleteDictionary(dictionaryId)
        dao.optimizeFtsIndex()
    }

    suspend fun updateDictionaryOrder(orderedDictionaryIds: List<Long>) = withContext(Dispatchers.IO) {
        if (orderedDictionaryIds.isEmpty()) return@withContext
        dao.updateDictionaryOrders(orderedDictionaryIds)
    }

    suspend fun setDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean) = withContext(Dispatchers.IO) {
        dao.updateDictionaryEnabled(dictionaryId = dictionaryId, isEnabled = isEnabled)
    }

    // --- Operações de Favoritos ("Palavras Salvas") ---

    fun observeAllSavedWords(): Flow<List<SavedWordEntity>> =
        savedWordDao.observeAllSavedWords()

    fun observeSavedWords(filterQuery: String): Flow<List<SavedWordEntity>> {
        val trimmed = filterQuery.trim()
        return if (trimmed.isEmpty()) {
            savedWordDao.observeAllSavedWords()
        } else {
            savedWordDao.observeFilteredSavedWords(trimmed)
        }
    }

    fun observeIsWordSaved(word: String, dictionaryTitle: String): Flow<Boolean> =
        savedWordDao.observeIsWordSaved(word = word, dictionaryTitle = dictionaryTitle)

    suspend fun toggleSavedWord(entry: DictionarySearchResult) = withContext(Dispatchers.IO) {
        val alreadySaved = savedWordDao.isWordSavedOnce(
            word = entry.headword,
            dictionaryTitle = entry.dictionaryTitle
        )
        if (alreadySaved) {
            savedWordDao.deleteByWordAndDictionary(
                word = entry.headword,
                dictionaryTitle = entry.dictionaryTitle
            )
        } else {
            val lastUsedColor = savedWordDao.getMostRecentHighlightColor()
                ?.let { HighlightColor.fromStorage(it) }
            val assignedColor = HighlightColor.pickRandomHighlightColor(lastUsedColor = lastUsedColor)
            savedWordDao.insertSavedWord(
                SavedWordEntity(
                    word = entry.headword,
                    dictionaryTitle = entry.dictionaryTitle,
                    phonetic = entry.phonetic,
                    partOfSpeech = entry.partOfSpeech,
                    definitionSummary = entry.definition,
                    savedAtEpochMillis = System.currentTimeMillis(),
                    highlightColor = assignedColor.name
                )
            )
        }
    }

    suspend fun removeSavedWordById(id: Long) = withContext(Dispatchers.IO) {
        savedWordDao.deleteById(id)
    }

    suspend fun updateHighlightColor(id: Long, color: HighlightColor) = withContext(Dispatchers.IO) {
        savedWordDao.updateHighlightColor(id = id, highlightColor = color.name)
    }

    // --- Busca Full-Text FTS5 ---

    fun searchEntries(
        rawQuery: String,
        dictionaryId: Long? = null,
        limit: Int = 50
    ): Flow<List<DictionarySearchResult>> = flow {
        val cleaned = rawQuery.trim()
        if (cleaned.isEmpty()) {
            emitAll(
                dao.observeRecentOrAlphabeticalEntries(
                    dictionaryId = dictionaryId,
                    limit = limit
                )
            )
            return@flow
        }

        val strictFtsQuery = Fts5QuerySanitizer.toPrefixMatchQuery(cleaned)
        if (strictFtsQuery.isEmpty()) {
            emit(emptyList())
            return@flow
        }

        val initialMatches = dao.lookupPopupEntriesFts(
            ftsQuery = strictFtsQuery,
            exactTerm = cleaned,
            dictionaryId = dictionaryId,
            limit = limit
        )
        if (initialMatches.isNotEmpty()) {
            emitAll(
                dao.searchEntriesFts(
                    ftsQuery = strictFtsQuery,
                    exactTerm = cleaned,
                    dictionaryId = dictionaryId,
                    limit = limit
                )
            )
            return@flow
        }

        val broadFtsQuery = Fts5QuerySanitizer.toBroadOrMatchQuery(cleaned)
        if (broadFtsQuery.isNotEmpty() && broadFtsQuery != strictFtsQuery) {
            emitAll(
                dao.searchEntriesFts(
                    ftsQuery = broadFtsQuery,
                    exactTerm = cleaned,
                    dictionaryId = dictionaryId,
                    limit = limit
                )
            )
        } else {
            emit(emptyList())
        }
    }.flowOn(Dispatchers.IO)

    // --- Importação Streaming em Lotes Transacionais de 1.000 Registros ---

    /**
     * Resolve o parser adequado via [DictionaryParserRegistry] (`.bgl` -> `BglParser`,
     * `.ld2` -> `Ld2Parser`, `.tar.xz`/`.tar.bz2`/`.tbz2`/`.ifo` -> `StarDictParser`,
     * `.tsv`/`.tsv.gz` -> `TsvDictionaryParser`) e insere os verbetes em lotes atômicos de
     * [batchSize] (padrão = 1.000 registros por transação).
     */
    fun importDictionary(
        fileName: String,
        source: DictionaryInputSource,
        batchSize: Int = DEFAULT_BATCH_SIZE,
        replaceExistingByCode: Boolean = false,
        metadataTransform: (DictionaryMetadata) -> DictionaryMetadata = { it }
    ): Flow<ImportProgress> = flow {
        emit(ImportProgress.ReadingMetadata)

        if (TarBz2StarDictExtractor.isSupportedTarArchiveFileName(fileName)) {
            val resolved = parserRegistry.resolve(fileName)
            val starDictParser = (resolved as? StarDictParser) ?: StarDictParser(cacheRootProvider)

            tarBz2Extractor.withExtractedBundle(fileName = fileName, source = source) { bundle ->
                val metadata = metadataTransform(starDictParser.parseMetadataFromBundle(fileName, bundle))
                persistEntriesInBatches(
                    metadata = metadata,
                    entriesFlow = starDictParser.parseEntriesFromBundle(bundle),
                    batchSize = batchSize,
                    replaceExistingByCode = replaceExistingByCode,
                    emitProgress = { emit(it) }
                )
            }
        } else {
            val parser = parserRegistry.resolve(fileName)
            val metadata = metadataTransform(parser.parseMetadata(fileName, source))
            persistEntriesInBatches(
                metadata = metadata,
                entriesFlow = parser.parseEntries(source),
                batchSize = batchSize,
                replaceExistingByCode = replaceExistingByCode,
                emitProgress = { emit(it) }
            )
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun persistEntriesInBatches(
        metadata: DictionaryMetadata,
        entriesFlow: Flow<ParsedDictionaryEntry>,
        batchSize: Int,
        replaceExistingByCode: Boolean,
        emitProgress: suspend (ImportProgress) -> Unit
    ) {
        // Sempre remove qualquer cópia parcial/antiga com o mesmo código (ex.: processo morto no meio
        // de uma importação anterior) antes de recomeçar do zero, preservando a ordem escolhida.
        val existingMeta = if (replaceExistingByCode) {
            withContext(Dispatchers.IO) {
                val existing = dao.findDictionaryByCode(metadata.code)
                dao.deleteDictionaryByCode(metadata.code)
                existing
            }
        } else {
            null
        }

        val dictionaryId = withContext(Dispatchers.IO) {
            val assignedOrder = existingMeta?.displayOrder ?: ((dao.getMaxDisplayOrder() ?: -1) + 1)
            val preservedEnabled = existingMeta?.isEnabled ?: true
            dao.insertDictionary(
                DictionaryEntity(
                    code = metadata.code,
                    title = metadata.title,
                    sourceLanguage = metadata.sourceLanguage,
                    targetLanguage = metadata.targetLanguage,
                    version = metadata.version,
                    author = metadata.author,
                    description = metadata.description,
                    displayOrder = assignedOrder,
                    isEnabled = preservedEnabled
                )
            )
        }

        try {
            val buffer = ArrayList<DictionaryEntryEntity>(batchSize)
            var totalImported = 0
            var batchesCommitted = 0

            suspend fun commitBuffer() {
                val batchSnapshot = buffer.toList()
                buffer.clear()
                withContext(Dispatchers.IO) { dao.insertEntriesBatchTransaction(batchSnapshot) }
                totalImported += batchSnapshot.size
                batchesCommitted++
                if (batchesCommitted % ENTRY_COUNT_UPDATE_INTERVAL_BATCHES == 0) {
                    withContext(Dispatchers.IO) { dao.updateDictionaryEntryCount(dictionaryId, totalImported) }
                }
                emitProgress(ImportProgress.ImportingBatch(metadata, totalImported))
                // Cede a thread para a UI / outras corrotinas entre lotes de 1.000 verbetes.
                yield()
            }

            entriesFlow.collect { parsed ->
                buffer.add(parsed.toEntity(dictionaryId))
                if (buffer.size >= batchSize) commitBuffer()
            }
            if (buffer.isNotEmpty()) commitBuffer()

            withContext(Dispatchers.IO) { dao.updateDictionaryEntryCount(dictionaryId, totalImported) }
            emitProgress(ImportProgress.OptimizingFtsIndex)
            // Otimização do índice FTS5 apenas uma vez, ao final de toda a importação.
            withContext(Dispatchers.IO) { dao.optimizeFtsIndex() }
            emitProgress(ImportProgress.Completed(dictionaryId, totalImported))
        } catch (throwable: Throwable) {
            // Falha ou cancelamento: remove tabelas parciais para permitir nova tentativa limpa.
            SafeLog.e("Falha ao importar '${metadata.code}'; removendo dados parciais.", throwable)
            withContext(NonCancellable) {
                runCatching { dao.deleteDictionary(dictionaryId) }
                    .onFailure { SafeLog.e("Não foi possível limpar importação parcial.", it) }
            }
            throw throwable
        }
    }

    private fun ParsedDictionaryEntry.toEntity(dictionaryId: Long): DictionaryEntryEntity =
        DictionaryEntryEntity(
            dictionaryId = dictionaryId,
            headword = headword,
            phonetic = phonetic,
            partOfSpeech = partOfSpeech,
            definition = definition,
            definitionHtml = definitionHtml,
            examples = examples.takeIf { it.isNotEmpty() }?.joinToString(separator = "\n"),
            synonyms = synonyms.takeIf { it.isNotEmpty() }?.joinToString(separator = ", "),
            etymology = etymology
        )

    companion object {
        const val DEFAULT_BATCH_SIZE = 1_000
        private const val ENTRY_COUNT_UPDATE_INTERVAL_BATCHES = 10

        /**
         * IMPORTANTE: o asset NÃO pode terminar em `.gz`. O Android Gradle Plugin remove a extensão `.gz`
         * e descompacta o arquivo ao empacotar, fazendo `assets.open("...tsv.gz")` falhar em runtime.
         * O nome lógico ([BUILTIN_DICTIONARY_FILE_NAME]) é usado apenas para escolher o parser TSV;
         * o conteúdo GZIP é detectado automaticamente pelos magic bytes.
         */
        const val BUILTIN_DICTIONARY_ASSET_PATH = "default_dict/oewn_2025_en.tsvgz"
        const val BUILTIN_DICTIONARY_FILE_NAME = "oewn_2025_en.tsv.gz"
        const val BUILTIN_DICTIONARY_CODE = "oewn_2025_en"

        val LEGACY_STARTER_CODES: List<String> = listOf(
            "lexico_pt_br",
            "english_basic_pd"
        )
    }
}
