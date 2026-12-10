// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.ui.popup.PopupTranslateOverlay
import io.github.dfortto.abdict.ui.theme.DictExpressiveTheme
import java.util.function.Consumer

class MainActivity : ComponentActivity() {

    private val viewModel: DictionaryViewModel by viewModels {
        DictionaryViewModel.Factory
    }

    private var crossWindowBlurListener: Consumer<Boolean>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        disableWindowTransitionAnimations()
        super.onCreate(savedInstanceState)

        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )

        setupCrossWindowBlurTracking()
        viewModel.ensureBuiltInDictionarySeeded(applicationContext)

        if (savedInstanceState == null) {
            processIncomingIntent(intent)
        }

        setContent {
            val activeSection by viewModel.activeSection.collectAsStateWithLifecycle()
            val query by viewModel.searchQuery.collectAsStateWithLifecycle()
            val savedWordsFilter by viewModel.savedWordsFilter.collectAsStateWithLifecycle()
            val dictionaries by viewModel.dictionaries.collectAsStateWithLifecycle()
            val selectedDictionaryId by viewModel.selectedDictionaryId.collectAsStateWithLifecycle()
            val results by viewModel.searchResults.collectAsStateWithLifecycle()
            val allSavedWords by viewModel.allSavedWords.collectAsStateWithLifecycle()
            val filteredSavedWords by viewModel.filteredSavedWords.collectAsStateWithLifecycle()
            val savedWordKeys by viewModel.savedWordKeys.collectAsStateWithLifecycle()
            val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
            val isReadOnlySelection by viewModel.isReadOnlySelection.collectAsStateWithLifecycle()
            val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsStateWithLifecycle()
            val cardOpacity by viewModel.cardOpacity.collectAsStateWithLifecycle()
            val isWindowBlurSupported by viewModel.isWindowBlurSupported.collectAsStateWithLifecycle()
            val autoFocusSearchToken by viewModel.autoFocusSearchToken.collectAsStateWithLifecycle()
            val importStatus by viewModel.importStatus.collectAsStateWithLifecycle()

            LaunchedEffect(cardOpacity, isWindowBlurSupported) {
                applyWindowBackgroundBlur(
                    opacity = cardOpacity,
                    blurSupported = isWindowBlurSupported
                )
            }

            DictExpressiveTheme(dynamicColor = dynamicColorEnabled) {
                PopupTranslateOverlay(
                    activeSection = activeSection,
                    query = query,
                    savedWordsFilter = savedWordsFilter,
                    dictionaries = dictionaries,
                    selectedDictionaryId = selectedDictionaryId,
                    results = results,
                    savedWords = filteredSavedWords,
                    totalSavedCount = allSavedWords.size,
                    savedWordKeys = savedWordKeys,
                    isSearching = isSearching,
                    isReadOnlySelection = isReadOnlySelection,
                    dynamicColorEnabled = dynamicColorEnabled,
                    cardOpacity = cardOpacity,
                    isWindowBlurSupported = isWindowBlurSupported,
                    autoFocusSearchToken = autoFocusSearchToken,
                    importStatus = importStatus,
                    onSelectSection = viewModel::onSelectSection,
                    onQueryChange = { newText -> viewModel.onQueryChange(newText, immediate = false) },
                    onSavedWordsFilterChange = viewModel::onSavedWordsFilterChange,
                    onSelectTermImmediate = viewModel::onSelectSynonymOrSuggestion,
                    onToggleSaveWord = viewModel::onToggleSaveWord,
                    onRemoveSavedWord = viewModel::onRemoveSavedWord,
                    onReopenSavedWord = viewModel::onReopenSavedWord,
                    onSelectDictionary = viewModel::onSelectDictionary,
                    onDeleteDictionary = viewModel::onDeleteDictionary,
                    onToggleDynamicColor = viewModel::onToggleDynamicColor,
                    onCardOpacityChange = viewModel::onCardOpacityChange,
                    onImportUri = { uri, displayName ->
                        viewModel.enqueueImportFromUri(this@MainActivity, uri, displayName)
                    },
                    onDismissImportMessage = viewModel::dismissStatusMessage,
                    onCopyEntry = ::copyEntryToClipboard,
                    onReplaceSelectedText = ::replaceCallingTextAndFinish,
                    onDismiss = ::finishWithoutTransition
                )
            }
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            crossWindowBlurListener?.let { listener ->
                windowManager.removeCrossWindowBlurEnabledListener(listener)
            }
            crossWindowBlurListener = null
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.ensureBuiltInDictionarySeeded(applicationContext)
        processIncomingIntent(intent)
    }

    private fun setupCrossWindowBlurTracking() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            viewModel.onWindowBlurSupportChanged(windowManager.isCrossWindowBlurEnabled)
            val listener = Consumer<Boolean> { enabled ->
                viewModel.onWindowBlurSupportChanged(enabled)
            }
            crossWindowBlurListener = listener
            windowManager.addCrossWindowBlurEnabledListener(listener)
        } else {
            viewModel.onWindowBlurSupportChanged(false)
        }
    }

    private fun applyWindowBackgroundBlur(opacity: Float, blurSupported: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val shouldBlur = blurSupported && opacity < 0.999f
            window.setBackgroundBlurRadius(if (shouldBlur) WINDOW_BLUR_RADIUS_PX else 0)
        }
    }

    private fun processIncomingIntent(incomingIntent: Intent?) {
        val processText = incomingIntent
            ?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val isReadOnly = if (incomingIntent?.action == Intent.ACTION_PROCESS_TEXT) {
            incomingIntent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        } else {
            true
        }

        if (processText != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            viewModel.handleLaunchIntent(
                selectedProcessText = processText,
                isReadOnly = isReadOnly
            )
        } else {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            viewModel.handleLaunchIntent(
                selectedProcessText = null,
                isReadOnly = true
            )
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
        clipboard.setPrimaryClip(ClipData.newPlainText(entry.headword, formatted))
    }

    private fun replaceCallingTextAndFinish(replacementText: String) {
        val resultIntent = Intent().apply {
            putExtra(Intent.EXTRA_PROCESS_TEXT, replacementText)
        }
        setResult(Activity.RESULT_OK, resultIntent)
        finishWithoutTransition()
    }

    private fun finishWithoutTransition() {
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
        private const val WINDOW_BLUR_RADIUS_PX = 60
    }
}
