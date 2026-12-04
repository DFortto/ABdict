// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.repository

import io.github.dfortto.abdict.data.local.AppDatabase
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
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
    private val database: AppDatabase,
    private val dao: DictionaryDao,
    private val savedWordDao: SavedWordDao,
    private val parserRegistry: DictionaryParserRegistry,
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") }
) {
    private val tarBz2Extractor = TarBz2StarDictExtractor(cacheRootProvider)
    @Volatile
    private var legacySamplePurged = false
    fun observeDictionaries(): Flow<List<DictionaryEntity>> = dao.observeDictionaries()

    suspend fun hasAnyEntries(): Boolean = dao.countAllEntries() > 0L

    suspend fun deleteDictionary(dictionaryId: Long) = withContext(Dispatchers.IO) {
        dao.deleteDictionary(dictionaryId)
        dao.optimizeFtsIndex()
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
            savedWordDao.insertSavedWord(
                SavedWordEntity(
                    word = entry.headword,
                    dictionaryTitle = entry.dictionaryTitle,
                    phonetic = entry.phonetic,
                    partOfSpeech = entry.partOfSpeech,
                    definitionSummary = entry.definition,
                    savedAtEpochMillis = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun removeSavedWordById(id: Long) = withContext(Dispatchers.IO) {
        savedWordDao.deleteById(id)
    }

    // --- Busca Full-Text FTS5 ---

    fun searchEntries(
        rawQuery: String,
        dictionaryId: Long? = null,
        limit: Int = 50
    ): Flow<List<DictionarySearchResult>> = flow {
        if (!legacySamplePurged) {
            dao.deleteDictionaryByCode(LEGACY_SAMPLE_CODE)
            legacySamplePurged = true
        }
        if (!hasAnyEntries()) {
            seedSampleDictionary().collect()
        }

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
     * `.ld2` -> `Ld2Parser`, `.tar.bz2`/`.tbz2`/`.ifo` -> `StarDictParser`, `.tsv` -> `TsvDictionaryParser`)
     * e insere os verbetes em lotes atômicos de [batchSize] (padrão = 1.000 registros por transação).
     *
     * Para pacotes `.tar.bz2` / `.tbz2`, extrai via streaming uma única vez para um diretório
     * temporário no `cacheDir`, delega ao [StarDictParser] e limpa os temporários em `finally`.
     */
    fun importDictionary(
        fileName: String,
        source: DictionaryInputSource,
        batchSize: Int = DEFAULT_BATCH_SIZE
    ): Flow<ImportProgress> = flow {
        emit(ImportProgress.ReadingMetadata)

        if (TarBz2StarDictExtractor.isTarBz2FileName(fileName)) {
            val resolved = parserRegistry.resolve(fileName)
            val starDictParser = (resolved as? StarDictParser) ?: StarDictParser(cacheRootProvider)

            tarBz2Extractor.withExtractedBundle(fileName = fileName, source = source) { bundle ->
                val metadata = starDictParser.parseMetadataFromBundle(fileName, bundle)
                persistEntriesInBatches(
                    metadata = metadata,
                    entriesFlow = starDictParser.parseEntriesFromBundle(bundle),
                    batchSize = batchSize,
                    emitProgress = { emit(it) }
                )
            }
        } else {
            val parser = parserRegistry.resolve(fileName)
            val metadata = parser.parseMetadata(fileName, source)
            persistEntriesInBatches(
                metadata = metadata,
                entriesFlow = parser.parseEntries(source),
                batchSize = batchSize,
                emitProgress = { emit(it) }
            )
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun persistEntriesInBatches(
        metadata: DictionaryMetadata,
        entriesFlow: Flow<ParsedDictionaryEntry>,
        batchSize: Int,
        emitProgress: suspend (ImportProgress) -> Unit
    ) {
        val dictionaryId = dao.insertDictionary(
            DictionaryEntity(
                code = metadata.code,
                title = metadata.title,
                sourceLanguage = metadata.sourceLanguage,
                targetLanguage = metadata.targetLanguage,
                version = metadata.version,
                author = metadata.author,
                description = metadata.description
            )
        )

        val buffer = ArrayList<DictionaryEntryEntity>(batchSize)
        var totalImported = 0

        entriesFlow.collect { parsed ->
            buffer.add(parsed.toEntity(dictionaryId))
            if (buffer.size >= batchSize) {
                val batchSnapshot = buffer.toList()
                dao.insertEntriesBatchTransaction(batchSnapshot)
                totalImported += batchSnapshot.size
                buffer.clear()
                emitProgress(ImportProgress.ImportingBatch(metadata, totalImported))
            }
        }

        if (buffer.isNotEmpty()) {
            val remainingSnapshot = buffer.toList()
            dao.insertEntriesBatchTransaction(remainingSnapshot)
            totalImported += remainingSnapshot.size
            buffer.clear()
            emitProgress(ImportProgress.ImportingBatch(metadata, totalImported))
        }

        dao.updateDictionaryEntryCount(dictionaryId, totalImported)
        emitProgress(ImportProgress.OptimizingFtsIndex)
        dao.optimizeFtsIndex()
        emitProgress(ImportProgress.Completed(dictionaryId, totalImported))
    }

    fun seedSampleDictionary(): Flow<ImportProgress> {
        val sampleBytes = PUBLIC_DOMAIN_ENGLISH_TSV.toByteArray(Charsets.UTF_8)
        return importDictionary(
            fileName = "english_basic_dictionary.tsv",
            source = DictionaryInputSource { ByteArrayInputStream(sampleBytes) }
        )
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
        private const val LEGACY_SAMPLE_CODE = "lexico_pt_br"

        /**
         * Dicionário inicial básico em inglês (100% em domínio público / livre, inspirado no GCIDE 1913
         * e conceitos léxicos abertos, sem qualquer material proprietário).
         */
        private val PUBLIC_DOMAIN_ENGLISH_TSV = """
            #code=english_basic_pd
            #title=English Basic Dictionary
            #source_lang=en
            #target_lang=en
            #version=1.0
            #author=Public Domain (GCIDE)
            #description=Free public-domain basic English dictionary preloaded for instant offline lookup.
            algorithm	A finite, step-by-step procedure or set of unambiguous rules for solving a problem or performing a computation.	/ˈæl.ɡə.ɹɪð.əm/	noun	A sorting algorithm arranges elements into a defined order.	procedure, method, routine	From Medieval Latin algorismus, after the mathematician Al-Khwarizmi.
            altruism	Unselfish regard for or devotion to the welfare and well-being of others.	/ˈæl.tɹu.ɪz.əm/	noun	Acts of pure altruism strengthen community trust.	benevolence, selflessness, philanthropy	From French altruisme, derived from Latin alter (other).
            ambiguous	Open to two or more interpretations; uncertain or indistinct in meaning.	/æmˈbɪɡ.ju.əs/	adjective	The wording of the contract remained ambiguous.	equivocal, unclear, vague	From Latin ambiguus, from ambigere (to wander about, waver).
            anomaly	Something that deviates from what is standard, normal, or expected.	/əˈnɒm.ə.li/	noun	Scientists investigated the temperature anomaly recorded in the data.	irregularity, aberration, exception	From Greek anomalia (inequality, unevenness).
            articulate	Able to express thoughts and ideas clearly, fluently, and coherently in speech or writing.	/ɑːˈtɪk.jʊ.lət/	adjective	She gave an articulate explanation of the theorem.	eloquent, fluent, clear	From Latin articulatus (jointed, distinct).
            authentic	Of undisputed origin and not a copy; genuine and reliable.	/ɔːˈθɛn.tɪk/	adjective	The archive preserves authentic manuscripts from the nineteenth century.	genuine, real, veritable	From Greek authentikos (original, principal).
            benevolent	Well-meaning, kindly, and charitable toward others.	/bəˈnɛv.ə.lənt/	adjective	A benevolent mentor guided the new scholars.	kind, charitable, humane	From Latin benevolens (wishing well).
            catalyst	A substance that increases the rate of a chemical reaction without itself being consumed; by extension, an agent that provokes rapid change.	/ˈkæt.ə.lɪst/	noun	The printing press served as a catalyst for literacy.	stimulus, spark, impetus	From Greek katalysis (dissolution).
            coherent	Logical, orderly, and consistent in structure or reasoning.	/kəʊˈhɪə.ɹənt/	adjective	The essay presented a coherent argument from start to finish.	logical, consistent, lucid	From Latin cohaerens (sticking together).
            compassion	Sympathetic consciousness of others' distress together with a desire to alleviate it.	/kəmˈpæʃ.ən/	noun	True compassion combines understanding with helpful action.	sympathy, mercy, kindness	From Late Latin compassio (fellow feeling).
            concise	Giving a lot of information clearly and in a few words; brief yet comprehensive.	/kənˈsaɪs/	adjective	Write a concise summary of the main findings.	succinct, brief, compact	From Latin concisus (cut short).
            curiosity	An eager desire to know, learn, or investigate something.	/ˌkjʊə.ɹiˈɒs.ɪ.ti/	noun	Intellectual curiosity drives scientific discovery.	inquisitiveness, wonder, interest	From Latin curiositas, from curiosus (careful, inquisitive).
            dictionary	A reference work containing an alphabetical list of words with information about their meanings, pronunciations, and origins.	/ˈdɪk.ʃə.nə.ɹi/	noun	Keep a reliable dictionary at hand while reading classic literature.	lexicon, wordbook, glossary	From Medieval Latin dictionarium, from dictio (a saying, word).
            diligent	Showing care, conscientiousness, and persistent effort in one's work or duties.	/ˈdɪl.ɪ.dʒənt/	adjective	Diligent study yields lasting comprehension.	industrious, assiduous, attentive	From Latin diligens (careful, attentive).
            eloquent	Marked by forceful, fluent, and persuasive expression in speech or writing.	/ˈɛl.ə.kwənt/	adjective	An eloquent address moved the entire assembly.	persuasive, expressive, articulate	From Latin eloquens, from eloqui (to speak out).
            empathy	The capacity to understand and share the feelings or perspective of another person.	/ˈɛm.pə.θi/	noun	Listening attentively builds empathy across cultures.	understanding, affinity, sensitivity	From Greek empatheia (affection, passion).
            empirical	Based on, concerned with, or verifiable by observation and experiment rather than pure theory alone.	/ɪmˈpɪɹ.ɪ.kəl/	adjective	The hypothesis was confirmed through empirical evidence.	observational, experimental, factual	From Greek empeirikos (experienced).
            ephemeral	Lasting for only a very short time; transitory and fleeting.	/ɪˈfɛm.ə.ɹəl/	adjective	Morning dew on the grass is ephemeral.	fleeting, transient, brief, short-lived	From Greek ephemeros (lasting only a day).
            equanimity	Mental calmness, composure, and evenness of temper, especially in a difficult situation.	/ˌɛk.wəˈnɪm.ɪ.ti/	noun	He accepted both praise and criticism with equanimity.	composure, serenity, poise	From Latin aequanimitas (evenness of mind).
            erudite	Having or showing great knowledge or learning acquired through reading and study.	/ˈɛɹ.jʊ.daɪt/	adjective	The professor published an erudite commentary on ancient history.	scholarly, learned, knowledgeable	From Latin eruditus (instructed, Accomplished).
            feasible	Possible to do easily, conveniently, or practically.	/ˈfiː.zə.bəl/	adjective	Solar power proved to be an economically feasible solution.	practicable, viable, achievable	From Old French faisable, from faire (to do).
            fortitude	Courage and inner strength in bearing pain, adversity, or peril.	/ˈfɔː.tɪ.tjuːd/	noun	The explorers endured the winter with remarkable fortitude.	endurance, courage, resilience	From Latin fortitudo, from fortis (strong).
            harmony	Agreement, accord, or pleasing arrangement of parts forming a consistent whole.	/ˈhɑː.mə.ni/	noun	Architecture seeks harmony between proportion and purpose.	concord, balance, unity	From Greek harmonia (joint, agreement, concord).
            hypothesis	A supposition or proposed explanation made on the basis of limited evidence as a starting point for further investigation.	/haɪˈpɒθ.ə.sɪs/	noun	Every scientific experiment tests a clear hypothesis.	proposition, premise, supposition	From Greek hypothesis (foundation, supposition).
            integrity	The quality of being honest and adhering firmly to sound moral principles; the state of being whole and undivided.	/ɪnˈtɛɡ.ɹɪ.ti/	noun	Data integrity ensures records remain accurate and unaltered.	honesty, probity, wholeness	From Latin integritas, from integer (whole, untouched).
            intuitive	Readily understood or perceived by instinct and immediate insight without conscious reasoning.	/ɪnˈtjuː.ɪ.tɪv/	adjective	A clean interface should feel natural and intuitive.	instinctive, natural, immediate	From Medieval Latin intuitivus, from intueri (to look upon).
            knowledge	Facts, information, and skills acquired through experience or education; the theoretical or practical understanding of a subject.	/ˈnɒl.ɪdʒ/	noun	Libraries preserve human knowledge across generations.	learning, understanding, scholarship	From Middle English knowleche, from knowen (to know).
            lexicon	The vocabulary of a person, language, or branch of knowledge; a dictionary, especially of ancient languages.	/ˈlɛk.sɪ.kən/	noun	Astronomy has contributed many terms to our everyday lexicon.	vocabulary, dictionary, glossary	From Greek lexikon (of or for words).
            lucid	Expressed clearly and easy to understand; bright or luminous.	/ˈluː.sɪd/	adjective	The textbook offers a lucid introduction to calculus.	clear, intelligible, transparent	From Latin lucidus (light, bright, clear).
            meticulous	Showing great attention to detail; very careful and precise.	/məˈtɪk.jʊ.ləs/	adjective	Restoring ancient scrolls requires meticulous care.	thorough, precise, scrupulous	From Latin meticulosus, from metus (fear, caution).
            paradigm	A typical example, pattern, or model of something; an overarching framework of concepts.	/ˈpæɹ.ə.daɪm/	noun	Relativity introduced a new paradigm in physics.	model, pattern, archetype	From Greek paradeigma (pattern, example).
            perseverance	Steadfast persistence in a course of action despite difficulty, obstacles, or delay in achieving success.	/ˌpɜː.sɪˈvɪə.ɹəns/	noun	Mastery of a language comes through daily perseverance.	persistence, tenacity, determination	From Latin perseverantia, from perseverare (to abide strictly).
            pragmatic	Dealing with things sensibly and realistically in a way that is based on practical rather than purely theoretical considerations.	/pɹæɡˈmæt.ɪk/	adjective	Engineers adopted a pragmatic approach to the bridge repair.	practical, realistic, sensible	From Greek pragmatikos (relating to fact or deed).
            resilience	The capacity to recover quickly from difficulties; toughness, or the ability of a substance to spring back into shape.	/ɹɪˈzɪl.jəns/	noun	Forest ecosystems often display surprising resilience after drought.	toughness, adaptability, elasticity	From Latin resiliens, from resilire (to leap back).
            serendipity	The occurrence and development of fortunate discoveries by chance in a happy or beneficial way.	/ˌsɛɹ.ənˈdɪp.ɪ.ti/	noun	Penicillin is a famous example of scientific serendipity.	fortunate chance, luck, discovery	Coined by Horace Walpole in 1754 from the tale The Three Princes of Serendip.
            synthesis	The combination of components or elements to form a connected whole.	/ˈsɪn.θə.sɪs/	noun	The book is a thoughtful synthesis of history and philosophy.	integration, fusion, union	From Greek synthesis (composition, putting together).
            ubiquitous	Present, appearing, or found everywhere at the same time.	/juːˈbɪk.wɪ.təs/	adjective	Mobile computing has become ubiquitous in modern life.	omnipresent, pervasive, universal	From New Latin ubiquitas, from Latin ubique (everywhere).
            wisdom	The quality of having experience, knowledge, and sound judgment; sagacity.	/ˈwɪz.dəm/	noun	Wisdom lies in applying knowledge with prudence and care.	sagacity, prudence, discernment	From Old English wisdom (learning, sagacity).
        """.trimIndent()
    }
}
