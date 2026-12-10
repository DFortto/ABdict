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
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.data.worker.DictionaryImportWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.launch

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
    private val uiPrefs: SharedPreferences? = null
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

    private val _autoFocusSearchToken = MutableStateFlow(0L)
    val autoFocusSearchToken: StateFlow<Long> = _autoFocusSearchToken.asStateFlow()

    private val _importStatus = MutableStateFlow(ImportUiStatus())
    val importStatus: StateFlow<ImportUiStatus> = _importStatus.asStateFlow()

    private var importObserverJob: Job? = null
    private var builtInObserverJob: Job? = null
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
     * Conjunto reativo de chaves `word_lower|dictionaryTitle` para verificar instantaneamente
     * em qualquer card ou item de lista se uma palavra já está favoritada.
     */
    val savedWordKeys: StateFlow<Set<String>> = allSavedWords
        .map { list ->
            list.mapTo(hashSetOf()) { savedKey(it.word, it.dictionaryTitle) }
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
     * o verbete completo seja emitido em uma única recomposição sem saltos de altura.
     */
    val searchUiState: StateFlow<PopupSearchUiState> = combine(
        _searchRequest,
        _selectedDictionaryId,
        resolvedSearchSnapshot
    ) { req, dictId, snapshot ->
        val isPending = !snapshot.hasResolved ||
            req.query != snapshot.query ||
            dictId != snapshot.dictionaryId
        PopupSearchUiState(
            query = req.query,
            results = if (snapshot.query == req.query && snapshot.dictionaryId == dictId) {
                snapshot.results
            } else {
                emptyList()
            },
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

    fun handleLaunchIntent(selectedProcessText: String?, isReadOnly: Boolean) {
        _activeSection.value = PopupSection.SEARCH
        val cleaned = selectedProcessText?.trim().orEmpty()
        if (cleaned.isNotEmpty()) {
            _isReadOnlySelection.value = isReadOnly
            _searchRequest.value = SearchRequest(query = cleaned, immediate = true)
        } else {
            _isReadOnlySelection.value = true
            _searchRequest.value = SearchRequest(query = "", immediate = true)
            _autoFocusSearchToken.value += 1L
        }
    }

    fun onSelectSection(section: PopupSection) {
        _activeSection.value = section
    }

    fun onQueryChange(newQuery: String, immediate: Boolean = false) {
        _searchRequest.value = SearchRequest(query = newQuery, immediate = immediate)
    }

    fun onSelectSynonymOrSuggestion(term: String) {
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

    fun onDeleteDictionary(dictionaryId: Long) {
        viewModelScope.launch {
            if (_selectedDictionaryId.value == dictionaryId) {
                _selectedDictionaryId.value = null
            }
            repository.deleteDictionary(dictionaryId)
        }
    }

    fun onReopenSavedWord(savedWord: SavedWordEntity) {
        _activeSection.value = PopupSection.SEARCH
        _searchRequest.value = SearchRequest(query = savedWord.word, immediate = true)
    }

    fun onSelectDictionary(dictionaryId: Long?) {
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

        fun markBuiltInDictionarySeeded(context: Context, code: String) {
            context.applicationContext
                .getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_BUILTIN_DICT_SEEDED_CODE, code)
                .apply()
        }

        fun savedKey(word: String, dictionaryTitle: String): String =
            "${word.trim().lowercase()}|${dictionaryTitle.trim().lowercase()}"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DictionaryApplication
                val prefs = app.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
                DictionaryViewModel(
                    repository = app.repository,
                    uiPrefs = prefs
                )
            }
        }
    }
}
