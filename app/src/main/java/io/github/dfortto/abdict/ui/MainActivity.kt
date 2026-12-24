// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.feature.copy.CopyAutoLookupFeature
import io.github.dfortto.abdict.feature.copy.CopyAutoLookupFeatureProvider
import io.github.dfortto.abdict.ui.onboarding.OnboardingScreen
import io.github.dfortto.abdict.ui.popup.CopyAutoLookupPermissionDialog
import io.github.dfortto.abdict.ui.popup.PopupTranslateOverlay
import io.github.dfortto.abdict.ui.popup.TtsVoicesDialog
import io.github.dfortto.abdict.ui.theme.DictExpressiveTheme
import io.github.dfortto.abdict.ui.tts.AndroidTtsManager
import io.github.dfortto.abdict.ui.tts.TtsSpeakResult
import io.github.dfortto.abdict.ui.tts.TtsVoiceOption
import io.github.dfortto.abdict.ui.tts.TtsVoicesLoadState

class MainActivity : ComponentActivity() {

    private val viewModel: DictionaryViewModel by viewModels {
        DictionaryViewModel.Factory
    }

    // Inicializado sob demanda (lazy) somente quando o usuário toca no ícone de pronúncia ou abre o seletor de vozes.
    private var ttsManager: AndroidTtsManager? = null
    private var showTtsVoicesDialog by mutableStateOf(false)
    private var ttsVoicesLoadState by mutableStateOf(TtsVoicesLoadState.LOADING)
    private var availableTtsVoices by mutableStateOf<List<TtsVoiceOption>>(emptyList())

    // Recurso isolado por flavor (stub no-op no flavor `play`, completo no flavor `github`).
    private val copyAutoLookupFeature: CopyAutoLookupFeature = CopyAutoLookupFeatureProvider.get()
    private var isCopyAutoLookupEnabled by mutableStateOf(false)
    private var hasCopyAutoLookupOverlayPermission by mutableStateOf(false)
    private var hasCopyAutoLookupAccessibilityPermission by mutableStateOf(false)
    private var showCopyAutoLookupPermissionDialog by mutableStateOf(false)
    private var pendingEnableCopyAutoLookup: Boolean = false
    private var pendingClipboardAutoLookup: Boolean = false

    // Estado reativo que identifica Samsung DeX (Novo/Clássico) ou janelas freeform/multi-janela.
    private var isDesktopOrFreeform by mutableStateOf(false)

    // Indica se a Activity foi iniciada dentro da Task de outro app (ex.: navegador no Samsung DeX).
    private var isEmbeddedInCallerTask by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        disableWindowTransitionAnimations()
        super.onCreate(savedInstanceState)

        isDesktopOrFreeform = detectDesktopOrFreeformMode(this)
        isEmbeddedInCallerTask = !isTaskRoot
        refreshCopyAutoLookupState()
        configureFullscreenOverlayWindow()
        // O fundo do card é sempre 100% opaco e o escurecimento translúcido é desenhado pelo Compose.
        viewModel.onWindowBlurSupportChanged(false)
        viewModel.ensureBuiltInDictionarySeeded(applicationContext)

        if (savedInstanceState == null) {
            processIncomingIntent(intent)
        }

        setContent {
            val activeSection by viewModel.activeSection.collectAsStateWithLifecycle()
            val searchUiState by viewModel.searchUiState.collectAsStateWithLifecycle()
            val savedWordsFilter by viewModel.savedWordsFilter.collectAsStateWithLifecycle()
            val dictionaries by viewModel.dictionaries.collectAsStateWithLifecycle()
            val selectedDictionaryId by viewModel.selectedDictionaryId.collectAsStateWithLifecycle()
            val allSavedWords by viewModel.allSavedWords.collectAsStateWithLifecycle()
            val filteredSavedWords by viewModel.filteredSavedWords.collectAsStateWithLifecycle()
            val savedWordKeys by viewModel.savedWordKeys.collectAsStateWithLifecycle()
            val isReadOnlySelection by viewModel.isReadOnlySelection.collectAsStateWithLifecycle()
            val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsStateWithLifecycle()
            val cardOpacity by viewModel.cardOpacity.collectAsStateWithLifecycle()
            val isWindowBlurSupported by viewModel.isWindowBlurSupported.collectAsStateWithLifecycle()
            val collapseSearchBarToken by viewModel.collapseSearchBarToken.collectAsStateWithLifecycle()
            val expandSearchBarToken by viewModel.expandSearchBarToken.collectAsStateWithLifecycle()
            val importStatus by viewModel.importStatus.collectAsStateWithLifecycle()
            val catalogState by viewModel.catalogState.collectAsStateWithLifecycle()
            val dictionaryVoiceNames by viewModel.dictionaryVoiceNames.collectAsStateWithLifecycle()
            val shouldShowOnboarding by viewModel.shouldShowOnboarding.collectAsStateWithLifecycle()
            val onboardingDownloadsCompleted by viewModel.onboardingDownloadsCompleted.collectAsStateWithLifecycle()

            DictExpressiveTheme(dynamicColor = dynamicColorEnabled) {
                if (shouldShowOnboarding) {
                    OnboardingScreen(
                        catalogState = catalogState,
                        installedDictionaries = dictionaries,
                        completedDownloadsCount = onboardingDownloadsCompleted,
                        isImporting = importStatus.isImporting,
                        isDesktopOrFreeform = isDesktopOrFreeform,
                        isEmbeddedInCallerTask = isEmbeddedInCallerTask,
                        onLoadCatalog = { forceRefresh ->
                            viewModel.loadDictionaryCatalog(this@MainActivity, forceRefresh = forceRefresh)
                        },
                        onSearchQueryChange = viewModel::onCatalogSearchQueryChange,
                        onDownloadSingle = { entry ->
                            viewModel.downloadAndImportCatalogDictionary(this@MainActivity, entry)
                        },
                        onDownloadBatch = { entries ->
                            viewModel.downloadAndImportCatalogBatch(this@MainActivity, entries)
                        },
                        onCancelDownload = viewModel::cancelCatalogDownload,
                        onCompleteOnboarding = viewModel::completeOnboarding
                    )
                } else {
                    PopupTranslateOverlay(
                        activeSection = activeSection,
                        query = searchUiState.query,
                        savedWordsFilter = savedWordsFilter,
                        dictionaries = dictionaries,
                        selectedDictionaryId = selectedDictionaryId,
                        results = searchUiState.results,
                        savedWords = filteredSavedWords,
                        totalSavedCount = allSavedWords.size,
                        savedWordKeys = savedWordKeys,
                        isSearching = searchUiState.isSearching,
                        isReadOnlySelection = isReadOnlySelection,
                        dynamicColorEnabled = dynamicColorEnabled,
                        cardOpacity = cardOpacity,
                        isWindowBlurSupported = isWindowBlurSupported,
                        isDesktopOrFreeform = isDesktopOrFreeform,
                        isEmbeddedInCallerTask = isEmbeddedInCallerTask,
                        collapseSearchBarToken = collapseSearchBarToken,
                        expandSearchBarToken = expandSearchBarToken,
                        importStatus = importStatus,
                        catalogState = catalogState,
                        onSelectSection = viewModel::onSelectSection,
                        onQueryChange = { newText -> viewModel.onQueryChange(newText, immediate = false) },
                        onSavedWordsFilterChange = viewModel::onSavedWordsFilterChange,
                        onSelectTermImmediate = viewModel::onSelectSynonymOrSuggestion,
                        onToggleSaveWord = viewModel::onToggleSaveWord,
                        onRemoveSavedWord = viewModel::onRemoveSavedWord,
                        onUpdateSavedWordHighlightColor = viewModel::updateHighlightColor,
                        onReopenSavedWord = viewModel::onReopenSavedWord,
                        onSelectDictionary = viewModel::onSelectDictionary,
                        onToggleDictionaryEnabled = viewModel::onToggleDictionaryEnabled,
                        onDeleteDictionary = viewModel::onDeleteDictionary,
                        onReorderDictionaries = viewModel::onReorderDictionaries,
                        onOpenCatalog = { forceRefresh ->
                            viewModel.loadDictionaryCatalog(this@MainActivity, forceRefresh = forceRefresh)
                        },
                        onCatalogSearchQueryChange = viewModel::onCatalogSearchQueryChange,
                        onDownloadCatalogEntry = { entry ->
                            viewModel.downloadAndImportCatalogDictionary(this@MainActivity, entry)
                        },
                        onCancelCatalogDownload = viewModel::cancelCatalogDownload,
                        onToggleDynamicColor = viewModel::onToggleDynamicColor,
                        onCardOpacityChange = viewModel::onCardOpacityChange,
                        onImportUri = { uri, displayName ->
                            viewModel.enqueueImportFromUri(this@MainActivity, uri, displayName)
                        },
                        onDismissImportMessage = viewModel::dismissStatusMessage,
                        onCopyEntry = ::copyEntryToClipboard,
                        onPronounceEntry = ::pronounceWord,
                        onReplaceSelectedText = ::replaceCallingTextAndFinish,
                        onOpenPronunciationVoices = ::openPronunciationVoicesDialog,
                        isCopyAutoLookupSupported = copyAutoLookupFeature.isSupported,
                        isCopyAutoLookupEnabled = isCopyAutoLookupEnabled,
                        onToggleCopyAutoLookup = ::handleToggleCopyAutoLookup,
                        onDismiss = ::finishWithoutTransition
                    )

                    if (showTtsVoicesDialog) {
                        TtsVoicesDialog(
                            dictionaries = dictionaries,
                            savedVoiceNamesByDictionary = dictionaryVoiceNames,
                            voicesLoadState = ttsVoicesLoadState,
                            availableVoices = availableTtsVoices,
                            onSelectVoice = viewModel::onSelectDictionaryVoice,
                            onPreviewVoice = ::previewTtsVoice,
                            onDismiss = {
                                ttsManager?.stop()
                                showTtsVoicesDialog = false
                            }
                        )
                    }

                    if (copyAutoLookupFeature.isSupported && showCopyAutoLookupPermissionDialog) {
                        CopyAutoLookupPermissionDialog(
                            hasOverlayPermission = hasCopyAutoLookupOverlayPermission,
                            hasAccessibilityPermission = hasCopyAutoLookupAccessibilityPermission,
                            onOpenOverlaySettings = {
                                copyAutoLookupFeature.openOverlayPermissionSettings(this@MainActivity)
                            },
                            onOpenAccessibilitySettings = {
                                copyAutoLookupFeature.openAccessibilityPermissionSettings(this@MainActivity)
                            },
                            onDismiss = {
                                showCopyAutoLookupPermissionDialog = false
                                pendingEnableCopyAutoLookup = false
                                refreshCopyAutoLookupState()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshCopyAutoLookupState()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pendingClipboardAutoLookup && copyAutoLookupFeature.isSupported) {
            pendingClipboardAutoLookup = false
            window.decorView.post {
                performPendingClipboardLookup()
            }
        }
    }

    override fun onStop() {
        ttsManager?.stop()
        super.onStop()
    }

    override fun onDestroy() {
        ttsManager?.shutdown()
        ttsManager = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        isDesktopOrFreeform = detectDesktopOrFreeformMode(this)
        isEmbeddedInCallerTask = !isTaskRoot
        viewModel.ensureBuiltInDictionarySeeded(applicationContext)
        processIncomingIntent(intent)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        isDesktopOrFreeform = detectDesktopOrFreeformMode(
            activity = this,
            configOverride = newConfig,
            multiWindowOverride = isInMultiWindowMode
        )
        isEmbeddedInCallerTask = !isTaskRoot
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isDesktopOrFreeform = detectDesktopOrFreeformMode(
            activity = this,
            configOverride = newConfig
        )
        isEmbeddedInCallerTask = !isTaskRoot
    }

    private fun configureFullscreenOverlayWindow() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
    }

    private fun processIncomingIntent(incomingIntent: Intent?) {
        val adjustMask = window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST

        if (copyAutoLookupFeature.isSupported &&
            incomingIntent?.getBooleanExtra(CopyAutoLookupFeature.EXTRA_AUTO_LOOKUP_CLIPBOARD, false) == true
        ) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or adjustMask)
            viewModel.prepareForAutoLookup()
            pendingClipboardAutoLookup = true
            if (hasWindowFocus()) {
                pendingClipboardAutoLookup = false
                window.decorView.post {
                    performPendingClipboardLookup()
                }
            }
            return
        }

        if (incomingIntent?.action == Intent.ACTION_SEND) {
            val rawSharedText = SharedTextExtractor.extractRawSharedText(incomingIntent, this)
            val cleanedSharedText = SharedTextExtractor.sanitizeSharedText(rawSharedText)
            val softInputState = if (cleanedSharedText != null) {
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            } else {
                WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            }
            window.setSoftInputMode(softInputState or adjustMask)
            viewModel.handleSharedTextIntent(cleanedSharedText)
            return
        }

        val isProcessTextIntent = incomingIntent?.action == Intent.ACTION_PROCESS_TEXT
        val processText = incomingIntent
            ?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val isReadOnly = if (isProcessTextIntent) {
            incomingIntent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        } else {
            true
        }

        // Mantém o teclado sempre oculto na abertura do pop-up; ele só sobe quando o usuário toca na lupa (🔍).
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or adjustMask)

        if (isProcessTextIntent || processText != null) {
            viewModel.handleLaunchIntent(
                selectedProcessText = processText,
                isReadOnly = isReadOnly,
                isProcessTextIntent = true
            )
        } else {
            viewModel.handleLaunchIntent(
                selectedProcessText = null,
                isReadOnly = true,
                isProcessTextIntent = false
            )
        }
    }

    private fun refreshCopyAutoLookupState() {
        if (!copyAutoLookupFeature.isSupported) {
            isCopyAutoLookupEnabled = false
            hasCopyAutoLookupOverlayPermission = false
            hasCopyAutoLookupAccessibilityPermission = false
            showCopyAutoLookupPermissionDialog = false
            pendingEnableCopyAutoLookup = false
            return
        }

        val overlayGranted = copyAutoLookupFeature.hasOverlayPermission(this)
        val accessibilityGranted = copyAutoLookupFeature.hasAccessibilityPermission(this)
        hasCopyAutoLookupOverlayPermission = overlayGranted
        hasCopyAutoLookupAccessibilityPermission = accessibilityGranted

        val allGranted = overlayGranted && accessibilityGranted
        if (pendingEnableCopyAutoLookup && allGranted) {
            copyAutoLookupFeature.setEnabled(this, true)
            pendingEnableCopyAutoLookup = false
            showCopyAutoLookupPermissionDialog = false
        }

        isCopyAutoLookupEnabled = copyAutoLookupFeature.isEnabled(this) && allGranted
    }

    private fun handleToggleCopyAutoLookup(desiredEnabled: Boolean) {
        if (!copyAutoLookupFeature.isSupported) return

        if (!desiredEnabled) {
            pendingEnableCopyAutoLookup = false
            showCopyAutoLookupPermissionDialog = false
            copyAutoLookupFeature.setEnabled(this, false)
            isCopyAutoLookupEnabled = false
            return
        }

        refreshCopyAutoLookupState()
        if (copyAutoLookupFeature.hasRequiredPermissions(this)) {
            copyAutoLookupFeature.setEnabled(this, true)
            isCopyAutoLookupEnabled = true
        } else {
            pendingEnableCopyAutoLookup = true
            showCopyAutoLookupPermissionDialog = true
        }
    }

    private fun performPendingClipboardLookup() {
        if (!copyAutoLookupFeature.isSupported || isFinishing || isDestroyed) return

        val rawClipboardText = runCatching {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0)?.coerceToText(this)?.toString()
            } else {
                null
            }
        }.getOrNull()

        val validTerm = copyAutoLookupFeature.validateCopiedLookupText(rawClipboardText)
        if (validTerm != null) {
            viewModel.handleLaunchIntent(
                selectedProcessText = validTerm,
                isReadOnly = true,
                isProcessTextIntent = true
            )
        } else {
            finishWithoutTransition()
        }
    }

    private fun copyEntryToClipboard(entry: DictionarySearchResult) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val formatted = buildString {
            append(entry.headword)
            entry.phonetic?.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
            append(": ")
            append(entry.definition)
        }
        copyAutoLookupFeature.markInternalCopy(formatted)
        clipboard.setPrimaryClip(ClipData.newPlainText(entry.headword, formatted))
    }

    private fun getOrCreateTtsManager(): AndroidTtsManager {
        return ttsManager ?: AndroidTtsManager(applicationContext).also { ttsManager = it }
    }

    private fun openPronunciationVoicesDialog() {
        showTtsVoicesDialog = true
        if (availableTtsVoices.isEmpty()) {
            ttsVoicesLoadState = TtsVoicesLoadState.LOADING
        }
        getOrCreateTtsManager().loadAvailableVoices { loadState, voices ->
            if (!isDestroyed) {
                ttsVoicesLoadState = loadState
                availableTtsVoices = voices
            }
        }
    }

    private fun previewTtsVoice(voiceOption: TtsVoiceOption) {
        val manager = getOrCreateTtsManager()
        handleTtsSpeakResult(manager.previewVoice(voiceOption))
    }

    private fun pronounceWord(word: String, languageHint: String?, dictionaryId: Long?) {
        val manager = getOrCreateTtsManager()
        val preferredVoiceName = dictionaryId?.let(viewModel::getSavedVoiceName)
        handleTtsSpeakResult(
            manager.speak(
                text = word,
                languageHint = languageHint,
                preferredVoiceName = preferredVoiceName
            )
        )
    }

    private fun handleTtsSpeakResult(result: TtsSpeakResult) {
        when (result) {
            TtsSpeakResult.SPOKEN -> Unit
            TtsSpeakResult.INITIALIZING -> {
                Toast.makeText(this, R.string.tts_initializing, Toast.LENGTH_SHORT).show()
            }
            TtsSpeakResult.LANGUAGE_NOT_SUPPORTED -> {
                Toast.makeText(this, R.string.tts_language_unavailable, Toast.LENGTH_SHORT).show()
            }
            TtsSpeakResult.UNAVAILABLE -> {
                Toast.makeText(this, R.string.tts_not_available, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun replaceCallingTextAndFinish(replacementText: String) {
        val resultIntent = Intent().apply {
            putExtra(Intent.EXTRA_PROCESS_TEXT, replacementText)
        }
        setResult(Activity.RESULT_OK, resultIntent)
        finishWithoutTransition()
    }

    private fun finishWithoutTransition() {
        ttsManager?.stop()
        finish()
        disableWindowTransitionAnimations()
    }

    private fun disableWindowTransitionAnimations() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        private const val SEM_DESKTOP_MODE_ENABLED = 1

        fun detectDesktopOrFreeformMode(
            activity: Activity,
            configOverride: Configuration? = null,
            multiWindowOverride: Boolean? = null
        ): Boolean {
            val isInMultiWindow = multiWindowOverride ?: activity.isInMultiWindowMode
            val config = configOverride ?: activity.resources.configuration
            val semDesktopEnabled = runCatching {
                val field = Configuration::class.java.getField("semDesktopModeEnabled")
                field.getInt(config) == SEM_DESKTOP_MODE_ENABLED
            }.getOrDefault(false)

            return isDesktopOrFreeformEnvironment(
                isInMultiWindowMode = isInMultiWindow,
                uiMode = config.uiMode,
                semDesktopModeEnabled = semDesktopEnabled,
                configurationDescription = runCatching { config.toString() }.getOrDefault("")
            )
        }

        internal fun isDesktopOrFreeformEnvironment(
            isInMultiWindowMode: Boolean,
            uiMode: Int,
            semDesktopModeEnabled: Boolean,
            configurationDescription: String
        ): Boolean {
            if (isInMultiWindowMode) return true
            if ((uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_DESK) {
                return true
            }
            if (semDesktopModeEnabled) return true
            return configurationDescription.contains("dexmode", ignoreCase = true)
        }
    }
}
