// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.dfortto.abdict.DictionaryApplication
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.SafeLog
import io.github.dfortto.abdict.data.catalog.CatalogDictionary
import io.github.dfortto.abdict.data.catalog.CatalogDownloadState
import io.github.dfortto.abdict.data.catalog.DictionaryCatalogRepository
import io.github.dfortto.abdict.data.catalog.DictionaryCatalogUiState
import io.github.dfortto.abdict.data.catalog.FreeDictDownloadPhase
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.HighlightColor
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.data.repository.ImportProgress
import io.github.dfortto.abdict.data.worker.DictionaryImportWorker
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.ui.tts.SharedPreferencesTtsVoicePreferences
import io.github.dfortto.abdict.ui.tts.TtsVoicePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

enum class PopupSection {
    SEARCH,
    SAVED_WORDS,
    DICTIONARIES
}

/**
 * Snapshot atômico do estado de busca do pop-up: evita atualizações parciais entre
 * consulta, lista de resultados e indicador de carregamento que causam tremor de altura.
 */
data class PopupSearchUiState(
    val query: String = "",
    val results: List<DictionarySearchResult> = emptyList(),
    val isSearching: Boolean = false
)

private data class ResolvedSearchSnapshot(
    val query: String = "",
    val dictionaryId: Long? = null,
    val results: List<DictionarySearchResult> = emptyList(),
    val hasResolved: Boolean = false
)

data class ImportUiStatus(
    val isImporting: Boolean = false,
    val isBuiltInIndexing: Boolean = false,
    val message: String? = null,
    val importedEntries: Int = 0,
    val totalEstimatedEntries: Int? = null
) {
    val progressFraction: Float?
        get() {
            val total = totalEstimatedEntries ?: return null
            if (total <= 0 || importedEntries <= 0) return null
            return (importedEntries.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
}

private data class SearchRequest(
    val query: String,
    val immediate: Boolean
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class DictionaryViewModel(
    private val repository: DictionaryRepository,
    private val catalogRepository: DictionaryCatalogRepository = DictionaryCatalogRepository(),
    private val uiPrefs: SharedPreferences? = null,
    private val ttsVoicePreferences: TtsVoicePreferences = SharedPreferencesTtsVoicePreferences(uiPrefs)
) : ViewModel() {

    private val _activeSection = MutableStateFlow(PopupSection.SEARCH)
    val activeSection: StateFlow<PopupSection> = _activeSection.asStateFlow()

    private val _searchRequest = MutableStateFlow(SearchRequest(query = "", immediate = true))
    val searchQuery: StateFlow<String> = _searchRequest
        .map { it.query }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ""
        )

    private val _savedWordsFilter = MutableStateFlow("")
    val savedWordsFilter: StateFlow<String> = _savedWordsFilter.asStateFlow()

    private val _selectedDictionaryId = MutableStateFlow<Long?>(null)
    val selectedDictionaryId: StateFlow<Long?> = _selectedDictionaryId.asStateFlow()

    // Quando o usuário toca em um item na aba Saved Words..., fixa estritamente aquele registro
    // salvo (palavra + definição + dicionário de origem) sem misturar outros dicionários ativos.
    private val _pinnedSavedWord = MutableStateFlow<SavedWordEntity?>(null)

    private val _dynamicColorEnabled = MutableStateFlow(
        uiPrefs?.getBoolean(PREF_DYNAMIC_COLOR, true) ?: true
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    private val _cardOpacity = MutableStateFlow(
        (uiPrefs?.getFloat(PREF_CARD_OPACITY, DEFAULT_CARD_OPACITY) ?: DEFAULT_CARD_OPACITY)
            .coerceIn(MIN_CARD_OPACITY, MAX_CARD_OPACITY)
    )
    val cardOpacity: StateFlow<Float> = _cardOpacity.asStateFlow()

    private val _isWindowBlurSupported = MutableStateFlow(false)
    val isWindowBlurSupported: StateFlow<Boolean> = _isWindowBlurSupported.asStateFlow()

    private val _isReadOnlySelection = MutableStateFlow(true)
    val isReadOnlySelection: StateFlow<Boolean> = _isReadOnlySelection.asStateFlow()

    // Incrementado a cada nova abertura/intent para garantir que a barra de busca permaneça recolhida.
    private val _collapseSearchBarToken = MutableStateFlow(0L)
    val collapseSearchBarToken: StateFlow<Long> = _collapseSearchBarToken.asStateFlow()

    // Incrementado quando um Intent.ACTION_SEND chega sem termo válido (vazio ou apenas URL)
    // para abrir o pop-up já com a barra de pesquisa pronta para digitação.
    private val _expandSearchBarToken = MutableStateFlow(0L)
    val expandSearchBarToken: StateFlow<Long> = _expandSearchBarToken.asStateFlow()

    private val _importStatus = MutableStateFlow(ImportUiStatus())
    val importStatus: StateFlow<ImportUiStatus> = _importStatus.asStateFlow()

    private val _hasCompletedOnboarding = MutableStateFlow(
        uiPrefs?.getBoolean(PREF_HAS_COMPLETED_ONBOARDING, false) ?: false
    )
    val hasCompletedOnboarding: StateFlow<Boolean> = _hasCompletedOnboarding.asStateFlow()

    private val _shouldShowOnboarding = MutableStateFlow(false)
    val shouldShowOnboarding: StateFlow<Boolean> = _shouldShowOnboarding.asStateFlow()

    private val _onboardingDownloadsCompleted = MutableStateFlow(0)
    val onboardingDownloadsCompleted: StateFlow<Int> = _onboardingDownloadsCompleted.asStateFlow()

    private val _catalogState = MutableStateFlow(DictionaryCatalogUiState())
    val catalogState: StateFlow<DictionaryCatalogUiState> = _catalogState.asStateFlow()

    private val _dictionaryVoiceNames = MutableStateFlow(ttsVoicePreferences.getAllSavedVoices())
    val dictionaryVoiceNames: StateFlow<Map<Long, String>> = _dictionaryVoiceNames.asStateFlow()

    private var importObserverJob: Job? = null
    private var builtInObserverJob: Job? = null
    private var catalogLoadJob: Job? = null
    private var freeDictDownloadJob: Job? = null
    private var builtInCheckTriggered: Boolean = false

    val dictionaries: StateFlow<List<DictionaryEntity>> = repository
        .observeDictionaries()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val allSavedWords: StateFlow<List<SavedWordEntity>> = repository
        .observeAllSavedWords()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    /**
     * Conjunto reativo de chaves `word_lower|dictionaryId` para verificar instantaneamente
     * em cada card se a palavra está favoritada naquele dicionário específico.
     */
    val savedWordKeys: StateFlow<Set<String>> = allSavedWords
        .map { list ->
            list.mapTo(hashSetOf()) { savedKey(it.word, it.dictionaryId) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptySet()
        )

    val filteredSavedWords: StateFlow<List<SavedWordEntity>> = _savedWordsFilter
        .debounce { q -> if (q.isBlank()) 0L else 80L }
        .distinctUntilChanged()
        .flatMapLatest { filter ->
            repository.observeSavedWords(filter)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val resolvedSearchSnapshot: StateFlow<ResolvedSearchSnapshot> = combine(
        _searchRequest.debounce { req ->
            if (req.immediate || req.query.isBlank()) 0L else 90L
        },
        _selectedDictionaryId
    ) { req, dictId ->
        req.query to dictId
    }
        .distinctUntilChanged()
        .flatMapLatest { (query, dictId) ->
            repository.searchEntries(rawQuery = query, dictionaryId = dictId).map { entries ->
                ResolvedSearchSnapshot(
                    query = query,
                    dictionaryId = dictId,
                    results = entries,
                    hasResolved = true
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ResolvedSearchSnapshot()
        )

    /**
     * Estado único e atômico de busca (termo + resultados + status de carregamento) para que
     * o verbete completo seja emitido em uma única recomposição sem saltos de altura e sempre
     * respeitando a prioridade personalizada (`displayOrder ASC`), inclusive em memória ao reordenar.
     */
    val searchUiState: StateFlow<PopupSearchUiState> = combine(
        _searchRequest,
        _selectedDictionaryId,
        resolvedSearchSnapshot,
        dictionaries,
        _pinnedSavedWord
    ) { req, dictId, snapshot, currentDictionaries, pinnedSaved ->
        if (pinnedSaved != null) {
            return@combine PopupSearchUiState(
                query = pinnedSaved.word,
                results = listOf(pinnedSaved.toSearchResult()),
                isSearching = false
            )
        }
        val isPending = !snapshot.hasResolved ||
            req.query != snapshot.query ||
            dictId != snapshot.dictionaryId
        val enabledDictionaryIds = currentDictionaries
            .asSequence()
            .filter { it.isEnabled }
            .map { it.id }
            .toHashSet()
        val dictionaryOrderById = currentDictionaries.mapIndexed { index, dict ->
            dict.id to index
        }.toMap()
        val orderedResults = if (snapshot.query == req.query && snapshot.dictionaryId == dictId) {
            val activeOnly = if (currentDictionaries.isEmpty()) {
                snapshot.results
            } else {
                snapshot.results.filter { it.dictionaryId in enabledDictionaryIds }
            }
            sortSearchResultsByDictionaryPriority(
                results = activeOnly,
                exactTerm = req.query.trim(),
                dictionaryOrderById = dictionaryOrderById
            )
        } else {
            emptyList()
        }
        PopupSearchUiState(
            query = req.query,
            results = orderedResults,
            isSearching = isPending
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = PopupSearchUiState(isSearching = true)
    )

    /**
     * Garante, sem travar a UI, que o dicionário inglês completo integrado
     * (`assets/default_dict/oewn_2025_en.tsvgz`) seja indexado em segundo plano via WorkManager
     * na primeira abertura ou migrado automaticamente para usuários que tinham a base antiga.
     */
    fun ensureBuiltInDictionarySeeded(context: Context) {
        if (builtInCheckTriggered) return
        builtInCheckTriggered = true

        val appContext = context.applicationContext
        val workManager = WorkManager.getInstance(appContext)
        observeBuiltInIndexingWork(appContext, workManager)

        viewModelScope.launch {
            val seededCode = uiPrefs?.getString(PREF_BUILTIN_DICT_SEEDED_CODE, null)
            val isMarkedComplete = seededCode == DictionaryRepository.BUILTIN_DICTIONARY_CODE
            val hasCurrentBuiltIn = repository.findDictionaryByCode(
                DictionaryRepository.BUILTIN_DICTIONARY_CODE
            ) != null
            val hasLegacyStarter = repository.hasLegacyStarterDictionary()
            val hasAnyEntries = repository.hasAnyEntries()

            when {
                // Importação concluída anteriormente (marcador só é gravado após sucesso total).
                isMarkedComplete && hasCurrentBuiltIn -> {
                    if (hasLegacyStarter) repository.purgeLegacyStarterDictionaries()
                }

                // Usuário removeu o dicionário integrado de propósito e ainda tem outros dicionários.
                isMarkedComplete && hasAnyEntries -> Unit

                // Primeira abertura, migração, ou importação anterior incompleta/interrompida
                // (existe cópia parcial sem marcador de conclusão): reindexa do zero em segundo plano.
                else -> {
                    _importStatus.value = ImportUiStatus(
                        isImporting = true,
                        isBuiltInIndexing = true,
                        message = appContext.getString(R.string.builtin_dict_indexing_start)
                    )
                    workManager.enqueueUniqueWork(
                        DictionaryImportWorker.UNIQUE_BUILTIN_WORK_NAME,
                        ExistingWorkPolicy.KEEP,
                        DictionaryImportWorker.buildBuiltInAssetRequest()
                    )
                }
            }
        }
    }

    private fun observeBuiltInIndexingWork(appContext: Context, workManager: WorkManager) {
        builtInObserverJob?.cancel()
        builtInObserverJob = viewModelScope.launch {
            var sawActiveWork = false
            workManager
                .getWorkInfosForUniqueWorkFlow(DictionaryImportWorker.UNIQUE_BUILTIN_WORK_NAME)
                .collect { infos ->
                    val info = infos.firstOrNull() ?: return@collect
                    // Não sobrescreve banner se uma importação manual do usuário estiver ativa
                    val current = _importStatus.value
                    if (current.isImporting && !current.isBuiltInIndexing) return@collect

                    when (info.state) {
                        WorkInfo.State.ENQUEUED,
                        WorkInfo.State.BLOCKED -> {
                            sawActiveWork = true
                            _importStatus.value = ImportUiStatus(
                                isImporting = true,
                                isBuiltInIndexing = true,
                                message = appContext.getString(R.string.builtin_dict_indexing_start)
                            )
                        }

                        WorkInfo.State.RUNNING -> {
                            sawActiveWork = true
                            val progressMsg = info.progress.getString(DictionaryImportWorker.KEY_STATUS_MESSAGE)
                                ?: appContext.getString(R.string.builtin_dict_indexing_start)
                            val imported = info.progress.getInt(DictionaryImportWorker.KEY_IMPORTED_COUNT, 0)
                            val total = info.progress.getInt(DictionaryImportWorker.KEY_TOTAL_ESTIMATED, 0)
                                .takeIf { it > 0 }
                            _importStatus.value = ImportUiStatus(
                                isImporting = true,
                                isBuiltInIndexing = true,
                                message = progressMsg,
                                importedEntries = imported,
                                totalEstimatedEntries = total
                            )
                        }

                        WorkInfo.State.SUCCEEDED -> {
                            if (sawActiveWork) {
                                val doneMsg = info.outputData.getString(DictionaryImportWorker.KEY_STATUS_MESSAGE)
                                val imported = info.outputData.getInt(DictionaryImportWorker.KEY_IMPORTED_COUNT, 0)
                                val total = info.outputData.getInt(DictionaryImportWorker.KEY_TOTAL_ESTIMATED, 0)
                                    .takeIf { it > 0 }
                                _importStatus.value = ImportUiStatus(
                                    isImporting = false,
                                    isBuiltInIndexing = false,
                                    message = doneMsg,
                                    importedEntries = imported,
                                    totalEstimatedEntries = total
                                )
                                sawActiveWork = false
                            }
                        }

                        WorkInfo.State.FAILED,
                        WorkInfo.State.CANCELLED -> {
                            if (sawActiveWork) {
                                val errMsg = info.outputData.getString(DictionaryImportWorker.KEY_STATUS_MESSAGE)
                                    ?: appContext.getString(R.string.work_import_error_unknown)
                                _importStatus.value = ImportUiStatus(
                                    isImporting = false,
                                    isBuiltInIndexing = false,
                                    message = errMsg
                                )
                                sawActiveWork = false
                                // Permite nova tentativa automática na próxima abertura do app.
                                builtInCheckTriggered = false
                            }
                        }
                    }
                }
        }
    }

    fun handleLaunchIntent(
        selectedProcessText: String?,
        isReadOnly: Boolean,
        isProcessTextIntent: Boolean = selectedProcessText != null
    ) {
        _pinnedSavedWord.value = null
        _activeSection.value = PopupSection.SEARCH
        _expandSearchBarToken.value = 0L
        _collapseSearchBarToken.value += 1L
        val cleaned = selectedProcessText?.trim().orEmpty()
        if (isProcessTextIntent) {
            // Nunca bloqueia ACTION_PROCESS_TEXT: tradução rápida continua instantânea.
            _shouldShowOnboarding.value = false
            _isReadOnlySelection.value = isReadOnly
            _searchRequest.value = SearchRequest(query = cleaned, immediate = true)
        } else {
            val showOnboardingNow = !_hasCompletedOnboarding.value
            _shouldShowOnboarding.value = showOnboardingNow
            _isReadOnlySelection.value = true
            _searchRequest.value = SearchRequest(query = "", immediate = true)
        }
    }

    /**
     * Trata texto compartilhado via [android.content.Intent.ACTION_SEND]:
     * - Com termo limpo válido: busca imediatamente e mantém a barra de busca recolhida.
     * - Sem termo válido (vazio ou somente URL): abre a barra de pesquisa pronta para digitação.
     */
    fun handleSharedTextIntent(sanitizedSharedText: String?) {
        _pinnedSavedWord.value = null
        _activeSection.value = PopupSection.SEARCH
        // Nunca bloqueia Compartilhar -> ABdict com o onboarding inicial.
        _shouldShowOnboarding.value = false
        _isReadOnlySelection.value = true

        val cleaned = sanitizedSharedText?.trim()?.takeIf { it.isNotEmpty() }
        if (cleaned != null) {
            _expandSearchBarToken.value = 0L
            _collapseSearchBarToken.value += 1L
            _searchRequest.value = SearchRequest(query = cleaned, immediate = true)
        } else {
            _expandSearchBarToken.value += 1L
            _searchRequest.value = SearchRequest(query = "", immediate = true)
        }
    }

    fun completeOnboarding() {
        _hasCompletedOnboarding.value = true
        _shouldShowOnboarding.value = false
        uiPrefs?.edit()?.putBoolean(PREF_HAS_COMPLETED_ONBOARDING, true)?.apply()
        _expandSearchBarToken.value = 0L
        _collapseSearchBarToken.value += 1L
    }

    fun onSelectSection(section: PopupSection) {
        _activeSection.value = section
    }

    fun onQueryChange(newQuery: String, immediate: Boolean = false) {
        _pinnedSavedWord.value = null
        _searchRequest.value = SearchRequest(query = newQuery, immediate = immediate)
    }

    fun onSelectSynonymOrSuggestion(term: String) {
        _pinnedSavedWord.value = null
        _activeSection.value = PopupSection.SEARCH
        _searchRequest.value = SearchRequest(query = term, immediate = true)
    }

    fun onSavedWordsFilterChange(newFilter: String) {
        _savedWordsFilter.value = newFilter
    }

    fun onToggleSaveWord(entry: DictionarySearchResult) {
        viewModelScope.launch {
            repository.toggleSavedWord(entry)
        }
    }

    fun onRemoveSavedWord(savedWordId: Long) {
        viewModelScope.launch {
            repository.removeSavedWordById(savedWordId)
        }
    }

    fun updateHighlightColor(savedWordId: Long, color: HighlightColor) {
        viewModelScope.launch {
            repository.updateHighlightColor(id = savedWordId, color = color)
        }
    }

    fun onDeleteDictionary(dictionaryId: Long) {
        ttsVoicePreferences.clearVoiceForDictionary(dictionaryId)
        _dictionaryVoiceNames.value = _dictionaryVoiceNames.value - dictionaryId
        viewModelScope.launch {
            if (_selectedDictionaryId.value == dictionaryId) {
                _selectedDictionaryId.value = null
            }
            repository.deleteDictionary(dictionaryId)
        }
    }

    fun onSelectDictionaryVoice(dictionaryId: Long, voiceName: String?) {
        val cleaned = voiceName?.trim()?.takeIf { it.isNotEmpty() }
        ttsVoicePreferences.setVoiceName(dictionaryId, cleaned)
        _dictionaryVoiceNames.value = if (cleaned == null) {
            _dictionaryVoiceNames.value - dictionaryId
        } else {
            _dictionaryVoiceNames.value + (dictionaryId to cleaned)
        }
    }

    fun getSavedVoiceName(dictionaryId: Long): String? {
        return _dictionaryVoiceNames.value[dictionaryId] ?: ttsVoicePreferences.getVoiceName(dictionaryId)
    }

    fun onReorderDictionaries(orderedDictionaryIds: List<Long>) {
        if (orderedDictionaryIds.size < 2) return
        viewModelScope.launch {
            repository.updateDictionaryOrder(orderedDictionaryIds)
        }
    }

    fun onToggleDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean) {
        viewModelScope.launch {
            if (!isEnabled && _selectedDictionaryId.value == dictionaryId) {
                _selectedDictionaryId.value = null
            }
            repository.setDictionaryEnabled(dictionaryId = dictionaryId, isEnabled = isEnabled)
        }
    }

    fun onReopenSavedWord(savedWord: SavedWordEntity) {
        val matchingActiveDictId = savedWord.dictionaryId.takeIf { id ->
            id > 0L && dictionaries.value.any { it.id == id && it.isEnabled }
        }
        _selectedDictionaryId.value = matchingActiveDictId
        _pinnedSavedWord.value = savedWord
        _activeSection.value = PopupSection.SEARCH
        _expandSearchBarToken.value = 0L
        _collapseSearchBarToken.value += 1L
        _searchRequest.value = SearchRequest(query = savedWord.word, immediate = true)
    }

    fun onSelectDictionary(dictionaryId: Long?) {
        _pinnedSavedWord.value = null
        _selectedDictionaryId.value = dictionaryId
    }

    fun onToggleDynamicColor() {
        val next = !_dynamicColorEnabled.value
        _dynamicColorEnabled.value = next
        uiPrefs?.edit()?.putBoolean(PREF_DYNAMIC_COLOR, next)?.apply()
    }

    fun onCardOpacityChange(newOpacity: Float) {
        val clamped = newOpacity.coerceIn(MIN_CARD_OPACITY, MAX_CARD_OPACITY)
        _cardOpacity.value = clamped
        uiPrefs?.edit()?.putFloat(PREF_CARD_OPACITY, clamped)?.apply()
    }

    fun onWindowBlurSupportChanged(supported: Boolean) {
        _isWindowBlurSupported.value = supported
    }

    fun dismissStatusMessage() {
        _importStatus.value = _importStatus.value.copy(message = null)
    }

    // --- Catálogo Multi-Fonte Open-Source (Wiktionary + reader.dict + FreeDict, sob demanda) ---

    fun loadDictionaryCatalog(context: Context, forceRefresh: Boolean = false) {
        val current = _catalogState.value
        if (current.isLoading) return
        if (!forceRefresh && current.entries.isNotEmpty() && current.errorMessage == null) return

        val appContext = context.applicationContext
        val displayLocale = appContext.resources.configuration.locales.get(0) ?: Locale.getDefault()

        catalogLoadJob?.cancel()
        catalogLoadJob = viewModelScope.launch {
            _catalogState.update {
                it.copy(isLoading = true, errorMessage = null, failedSources = emptyList())
            }
            try {
                val result = catalogRepository.fetchCatalog(
                    forceRefresh = forceRefresh,
                    displayLocale = displayLocale
                )
                _catalogState.update {
                    it.copy(
                        isLoading = false,
                        entries = result.entries,
                        errorMessage = null,
                        failedSources = result.failedSources
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                SafeLog.w("Falha ao carregar catálogo de dicionários.", throwable)
                _catalogState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = appContext.getString(R.string.catalog_error_offline)
                    )
                }
            }
        }
    }

    fun onCatalogSearchQueryChange(newQuery: String) {
        _catalogState.update { it.copy(searchQuery = newQuery) }
    }

    fun downloadAndImportCatalogDictionary(context: Context, entry: CatalogDictionary) {
        downloadAndImportCatalogBatch(context, listOf(entry))
    }

    fun downloadAndImportCatalogBatch(
        context: Context,
        entries: List<CatalogDictionary>
    ) {
        val queue = entries.distinctBy { it.id }
        if (queue.isEmpty()) return
        if (_catalogState.value.activeDownload != null || _importStatus.value.isImporting) {
            return
        }

        val appContext = context.applicationContext

        freeDictDownloadJob?.cancel()
        freeDictDownloadJob = viewModelScope.launch {
            var completedInBatch = 0
            var totalEntriesInBatch = 0

            try {
                for ((index, entry) in queue.withIndex()) {
                    val remainingQueued = queue.drop(index + 1).mapTo(linkedSetOf()) { it.id }
                    val archiveName = DictionaryCatalogRepository.archiveFileNameFor(entry)
                    val tempArchiveFile = File(
                        appContext.cacheDir,
                        "catalog_dl_${UUID.randomUUID()}_$archiveName"
                    )
                    val expectedSize = entry.sizeBytes ?: 0L

                    _catalogState.update {
                        it.copy(
                            activeDownload = CatalogDownloadState(
                                dictionaryId = entry.id,
                                title = entry.title,
                                phase = FreeDictDownloadPhase.DOWNLOADING,
                                progressFraction = if (expectedSize > 0L) 0f else null,
                                totalBytes = expectedSize
                            ),
                            queuedIds = remainingQueued
                        )
                    }
                    _importStatus.value = ImportUiStatus(
                        isImporting = true,
                        isBuiltInIndexing = false,
                        message = appContext.getString(R.string.catalog_downloading_title, entry.title)
                    )

                    try {
                        catalogRepository.downloadArchive(
                            downloadUrl = entry.downloadUrl,
                            destinationFile = tempArchiveFile,
                            expectedSizeBytes = expectedSize,
                            onProgress = { downloaded, total ->
                                val fraction = if (total > 0L) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    null
                                }
                                _catalogState.update { state ->
                                    val active = state.activeDownload ?: return@update state
                                    state.copy(
                                        activeDownload = active.copy(
                                            phase = FreeDictDownloadPhase.DOWNLOADING,
                                            progressFraction = fraction,
                                            downloadedBytes = downloaded,
                                            totalBytes = total
                                        )
                                    )
                                }
                            }
                        )

                        _catalogState.update { state ->
                            val active = state.activeDownload ?: return@update state
                            state.copy(
                                activeDownload = active.copy(
                                    phase = FreeDictDownloadPhase.INDEXING,
                                    progressFraction = null,
                                    indexedEntries = 0
                                )
                            )
                        }

                        var importedTotal = 0
                        val estimatedTotal = entry.entryCount?.takeIf { it > 0 }
                        repository.importDictionary(
                            fileName = archiveName,
                            source = DictionaryInputSource { tempArchiveFile.inputStream() },
                            batchSize = DictionaryRepository.DEFAULT_BATCH_SIZE,
                            replaceExistingByCode = true,
                            metadataTransform = { parsed ->
                                parsed.copy(
                                    code = entry.id,
                                    title = entry.title,
                                    sourceLanguage = entry.sourceLang,
                                    targetLanguage = entry.targetLang,
                                    version = entry.version ?: parsed.version,
                                    author = "${entry.sourceName} • ${entry.license}",
                                    description = parsed.description?.takeIf { it.isNotBlank() }
                                        ?: "${entry.sourceName} (${entry.sourceLang}-${entry.targetLang}) • ${entry.license}",
                                    estimatedEntryCount = parsed.estimatedEntryCount ?: estimatedTotal
                                )
                            }
                        ).collect { progress ->
                            when (progress) {
                                ImportProgress.ReadingMetadata -> {
                                    _importStatus.value = ImportUiStatus(
                                        isImporting = true,
                                        isBuiltInIndexing = false,
                                        message = appContext.getString(R.string.work_import_reading_metadata)
                                    )
                                }

                                is ImportProgress.ImportingBatch -> {
                                    importedTotal = progress.importedEntries
                                    val totalEst = progress.metadata.estimatedEntryCount ?: estimatedTotal
                                    val fraction = if (totalEst != null && totalEst > 0) {
                                        (importedTotal.toFloat() / totalEst.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        null
                                    }
                                    _catalogState.update { state ->
                                        val active = state.activeDownload ?: return@update state
                                        state.copy(
                                            activeDownload = active.copy(
                                                phase = FreeDictDownloadPhase.INDEXING,
                                                progressFraction = fraction,
                                                indexedEntries = importedTotal
                                            )
                                        )
                                    }
                                    _importStatus.value = ImportUiStatus(
                                        isImporting = true,
                                        isBuiltInIndexing = false,
                                        message = appContext.getString(
                                            R.string.work_import_progress_batch,
                                            entry.title,
                                            importedTotal
                                        ),
                                        importedEntries = importedTotal,
                                        totalEstimatedEntries = totalEst
                                    )
                                }

                                ImportProgress.OptimizingFtsIndex -> {
                                    _catalogState.update { state ->
                                        val active = state.activeDownload ?: return@update state
                                        state.copy(
                                            activeDownload = active.copy(
                                                phase = FreeDictDownloadPhase.INDEXING,
                                                progressFraction = null
                                            )
                                        )
                                    }
                                    _importStatus.value = ImportUiStatus(
                                        isImporting = true,
                                        isBuiltInIndexing = false,
                                        message = appContext.getString(R.string.work_import_optimizing_fts),
                                        importedEntries = importedTotal,
                                        totalEstimatedEntries = estimatedTotal
                                    )
                                }

                                is ImportProgress.Completed -> {
                                    importedTotal = progress.totalEntries
                                }
                            }
                        }

                        completedInBatch++
                        totalEntriesInBatch += importedTotal
                        _onboardingDownloadsCompleted.value += 1
                    } finally {
                        withContext(NonCancellable + Dispatchers.IO) {
                            runCatching {
                                if (tempArchiveFile.exists()) {
                                    tempArchiveFile.delete()
                                }
                            }
                        }
                    }
                }

                _catalogState.update {
                    it.copy(activeDownload = null, queuedIds = emptySet())
                }
                _importStatus.value = ImportUiStatus(
                    isImporting = false,
                    isBuiltInIndexing = false,
                    message = appContext.getString(R.string.work_import_completed, totalEntriesInBatch),
                    importedEntries = totalEntriesInBatch
                )
            } catch (cancelled: CancellationException) {
                _catalogState.update {
                    it.copy(activeDownload = null, queuedIds = emptySet())
                }
                _importStatus.value = ImportUiStatus(
                    isImporting = false,
                    isBuiltInIndexing = false,
                    message = appContext.getString(R.string.catalog_download_cancelled)
                )
                throw cancelled
            } catch (throwable: Throwable) {
                SafeLog.e("Falha ao baixar/importar dicionário do catálogo (concluídos=$completedInBatch).", throwable)
                _catalogState.update {
                    it.copy(activeDownload = null, queuedIds = emptySet())
                }
                val detail = throwable.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: appContext.getString(R.string.catalog_error_offline)
                _importStatus.value = ImportUiStatus(
                    isImporting = false,
                    isBuiltInIndexing = false,
                    message = appContext.getString(R.string.catalog_download_error, detail)
                )
            }
        }
    }

    fun cancelCatalogDownload() {
        freeDictDownloadJob?.cancel()
        freeDictDownloadJob = null
    }

    fun enqueueImportFromUri(context: Context, uri: Uri, displayName: String) {
        val appContext = context.applicationContext
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val workManager = WorkManager.getInstance(appContext)
        val request = DictionaryImportWorker.buildRequest(uri = uri, displayName = displayName)

        _importStatus.value = ImportUiStatus(
            isImporting = true,
            isBuiltInIndexing = false,
            message = appContext.getString(R.string.work_import_enqueued)
        )

        workManager.enqueueUniqueWork(
            DictionaryImportWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )

        importObserverJob?.cancel()
        importObserverJob = viewModelScope.launch {
            workManager.getWorkInfoByIdFlow(request.id).collect { info ->
                if (info == null) return@collect
                when (info.state) {
                    WorkInfo.State.ENQUEUED,
                    WorkInfo.State.BLOCKED -> {
                        _importStatus.value = ImportUiStatus(
                            isImporting = true,
                            isBuiltInIndexing = false,
                            message = appContext.getString(R.string.work_import_enqueued)
                        )
                    }

                    WorkInfo.State.RUNNING -> {
                        val progressMsg = info.progress.getString(DictionaryImportWorker.KEY_STATUS_MESSAGE)
                            ?: appContext.getString(R.string.work_import_reading_metadata)
                        val imported = info.progress.getInt(DictionaryImportWorker.KEY_IMPORTED_COUNT, 0)
                        val total = info.progress.getInt(DictionaryImportWorker.KEY_TOTAL_ESTIMATED, 0)
                            .takeIf { it > 0 }
                        _importStatus.value = ImportUiStatus(
                            isImporting = true,
                            isBuiltInIndexing = false,
                            message = progressMsg,
                            importedEntries = imported,
                            totalEstimatedEntries = total
                        )
                    }

                    WorkInfo.State.SUCCEEDED -> {
                        val doneMsg = info.outputData.getString(DictionaryImportWorker.KEY_STATUS_MESSAGE)
                        _importStatus.value = ImportUiStatus(
                            isImporting = false,
                            isBuiltInIndexing = false,
                            message = doneMsg
                        )
                    }

                    WorkInfo.State.FAILED,
                    WorkInfo.State.CANCELLED -> {
                        val errMsg = info.outputData.getString(DictionaryImportWorker.KEY_STATUS_MESSAGE)
                            ?: appContext.getString(R.string.work_import_error_unknown)
                        _importStatus.value = ImportUiStatus(
                            isImporting = false,
                            isBuiltInIndexing = false,
                            message = errMsg
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val MIN_CARD_OPACITY = 0.95f
        const val MAX_CARD_OPACITY = 1.00f
        const val DEFAULT_CARD_OPACITY = 0.98f

        private const val UI_PREFS_NAME = "dictapp_ui_preferences"
        private const val PREF_CARD_OPACITY = "pref_card_opacity"
        private const val PREF_DYNAMIC_COLOR = "pref_dynamic_color"
        private const val PREF_BUILTIN_DICT_SEEDED_CODE = "pref_builtin_dict_seeded_code"
        internal const val PREF_HAS_COMPLETED_ONBOARDING = "pref_has_completed_onboarding"

        fun markBuiltInDictionarySeeded(context: Context, code: String) {
            context.applicationContext
                .getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_BUILTIN_DICT_SEEDED_CODE, code)
                .apply()
        }

        fun savedKey(word: String, dictionaryId: Long): String =
            "${word.trim().lowercase(Locale.ROOT)}|$dictionaryId"

        private fun SavedWordEntity.toSearchResult(): DictionarySearchResult =
            DictionarySearchResult(
                id = -id.coerceAtLeast(1L),
                dictionaryId = dictionaryId,
                dictionaryTitle = dictionaryTitle,
                headword = word,
                phonetic = phonetic,
                partOfSpeech = partOfSpeech,
                definition = definitionSummary,
                definitionHtml = null,
                examples = null,
                synonyms = null,
                etymology = null,
                matchedSnippet = null,
                relevanceScore = 0.0
            )

        internal fun sortSearchResultsByDictionaryPriority(
            results: List<DictionarySearchResult>,
            exactTerm: String,
            dictionaryOrderById: Map<Long, Int>
        ): List<DictionarySearchResult> {
            if (results.size <= 1) return results
            return results.sortedWith(
                compareBy<DictionarySearchResult>(
                    { entry ->
                        if (exactTerm.isNotEmpty() && entry.headword.equals(exactTerm, ignoreCase = true)) 0 else 1
                    },
                    { entry ->
                        dictionaryOrderById[entry.dictionaryId] ?: entry.dictionaryDisplayOrder
                    },
                    { entry -> entry.dictionaryId },
                    { entry -> entry.relevanceScore },
                    { entry -> entry.headword.lowercase() }
                )
            )
        }

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DictionaryApplication
                val prefs = app.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
                DictionaryViewModel(
                    repository = app.repository,
                    catalogRepository = app.dictionaryCatalogRepository,
                    uiPrefs = prefs
                )
            }
        }
    }
}
