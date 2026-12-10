// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.popup

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.ui.DictionaryViewModel
import io.github.dfortto.abdict.ui.ImportUiStatus
import io.github.dfortto.abdict.ui.PopupSection
import io.github.dfortto.abdict.ui.components.ABdictLogoIcon
import io.github.dfortto.abdict.ui.components.BabylonHtmlText
import io.github.dfortto.abdict.ui.components.rememberHighlightedFtsSnippet
import io.github.dfortto.abdict.ui.theme.DictExpressiveTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * MIME types aceitos no seletor `OpenDocument` para suportar arquivos binários `.bgl` (Babylon),
 * `.ld2` (Lingoes), pacotes StarDict compactados (`.tar.bz2` / `.tbz2` / `.ifo`) e `.tsv`.
 */
private val SUPPORTED_DICTIONARY_MIME_TYPES = arrayOf(
    "*/*",
    "application/octet-stream",
    "application/x-bzip2",
    "application/x-bzip",
    "application/x-tar"
)

private const val DEFAULT_IMPORT_FILENAME = "dictionary.bgl"

private val POPUP_CARD_CORNER_RADIUS = 24.dp
private const val WIDE_SCREEN_MIN_WIDTH_DP = 600

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PopupTranslateOverlay(
    activeSection: PopupSection,
    query: String,
    savedWordsFilter: String,
    dictionaries: List<DictionaryEntity>,
    selectedDictionaryId: Long?,
    results: List<DictionarySearchResult>,
    savedWords: List<SavedWordEntity>,
    totalSavedCount: Int,
    savedWordKeys: Set<String>,
    isSearching: Boolean,
    isReadOnlySelection: Boolean,
    dynamicColorEnabled: Boolean,
    cardOpacity: Float,
    isWindowBlurSupported: Boolean,
    isDesktopOrFreeform: Boolean = false,
    autoFocusSearchToken: Long,
    importStatus: ImportUiStatus,
    onSelectSection: (PopupSection) -> Unit,
    onQueryChange: (String) -> Unit,
    onSavedWordsFilterChange: (String) -> Unit,
    onSelectTermImmediate: (String) -> Unit,
    onToggleSaveWord: (DictionarySearchResult) -> Unit,
    onRemoveSavedWord: (Long) -> Unit,
    onReopenSavedWord: (SavedWordEntity) -> Unit,
    onSelectDictionary: (Long?) -> Unit,
    onDeleteDictionary: (Long) -> Unit,
    onToggleDynamicColor: () -> Unit,
    onCardOpacityChange: (Float) -> Unit,
    onImportUri: (Uri, String) -> Unit,
    onDismissImportMessage: () -> Unit,
    onCopyEntry: (DictionarySearchResult) -> Unit,
    onPronounceEntry: (word: String, languageHint: String?) -> Unit = { _, _ -> },
    onReplaceSelectedText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isWideScreen = configuration.screenWidthDp > WIDE_SCREEN_MIN_WIDTH_DP
    val maxScrollableContentHeight = (configuration.screenHeightDp * 0.65f).dp.coerceIn(180.dp, 420.dp)
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var showAboutDialog by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var isInlineSearchVisible by remember { mutableStateOf(query.isBlank()) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(2000L)
            copiedFeedback = false
        }
    }

    LaunchedEffect(autoFocusSearchToken) {
        if (autoFocusSearchToken > 0L) {
            isInlineSearchVisible = true
        }
    }

    LaunchedEffect(isInlineSearchVisible, activeSection) {
        if (isInlineSearchVisible && activeSection == PopupSection.SEARCH) {
            delay(90L)
            runCatching {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fileName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            } ?: DEFAULT_IMPORT_FILENAME
            onImportUri(uri, fileName)
        }
    }

    fun launchDictionaryFilePicker() {
        filePickerLauncher.launch(SUPPORTED_DICTIONARY_MIME_TYPES)
    }

    LaunchedEffect(importStatus.isImporting, importStatus.message) {
        if (!importStatus.isImporting && importStatus.message != null) {
            delay(3500L)
            onDismissImportMessage()
        }
    }

    fun requestDismiss() {
        keyboardController?.hide()
        focusManager.clearFocus()
        onDismiss()
    }

    BackHandler {
        when {
            activeSection != PopupSection.SEARCH -> onSelectSection(PopupSection.SEARCH)
            isInlineSearchVisible && query.isNotBlank() -> {
                isInlineSearchVisible = false
                keyboardController?.hide()
                focusManager.clearFocus()
            }
            else -> requestDismiss()
        }
    }

    val tabLabelStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = when {
            isWideScreen -> 13.sp
            configuration.screenWidthDp >= 380 -> 12.sp
            else -> 11.sp
        }
    )

    val selectedTabIndex = when (activeSection) {
        PopupSection.SEARCH -> 0
        PopupSection.SAVED_WORDS -> 1
        PopupSection.DICTIONARIES -> 2
    }

    val cardContent: @Composable ColumnScope.() -> Unit = {
            PopupTopBar(
                dynamicColorEnabled = dynamicColorEnabled,
                cardOpacity = cardOpacity,
                isWindowBlurSupported = isWindowBlurSupported,
                onOpenSavedWords = {
                    isInlineSearchVisible = false
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    onSelectSection(PopupSection.SAVED_WORDS)
                },
                onOpenDictionaries = {
                    isInlineSearchVisible = false
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    onSelectSection(PopupSection.DICTIONARIES)
                },
                onToggleDynamicColor = onToggleDynamicColor,
                onCardOpacityChange = onCardOpacityChange,
                onImportDictionary = ::launchDictionaryFilePicker,
                onOpenFeedback = { showFeedbackDialog = true },
                onOpenAbout = { showAboutDialog = true },
                onClose = ::requestDismiss
            )

            Spacer(modifier = Modifier.height(8.dp))

            PrimaryTabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Tab(
                    selected = activeSection == PopupSection.SEARCH,
                    onClick = {
                        if (activeSection != PopupSection.SEARCH) {
                            isInlineSearchVisible = query.isBlank()
                            onSelectSection(PopupSection.SEARCH)
                        } else {
                            val nextVisible = !isInlineSearchVisible
                            isInlineSearchVisible = nextVisible
                            if (!nextVisible) {
                                keyboardController?.hide()
                                focusManager.clearFocus()
                            }
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.nav_search),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                )

                val savedLabel = if (totalSavedCount > 0) {
                    stringResource(R.string.nav_saved_words_with_count, totalSavedCount)
                } else {
                    stringResource(R.string.nav_saved_words)
                }
                Tab(
                    selected = activeSection == PopupSection.SAVED_WORDS,
                    onClick = {
                        isInlineSearchVisible = false
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onSelectSection(PopupSection.SAVED_WORDS)
                    },
                    text = {
                        Text(
                            text = savedLabel,
                            style = tabLabelStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )

                Tab(
                    selected = activeSection == PopupSection.DICTIONARIES,
                    onClick = {
                        isInlineSearchVisible = false
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onSelectSection(PopupSection.DICTIONARIES)
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.nav_dictionaries),
                            style = tabLabelStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            AnimatedVisibility(
                visible = importStatus.isImporting || importStatus.message != null
            ) {
                ImportStatusBanner(
                    importStatus = importStatus,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            val sectionModifier = if (isDesktopOrFreeform) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier.fillMaxWidth()
            }

            when (activeSection) {
                PopupSection.SAVED_WORDS -> {
                    SavedWordsSection(
                        filterQuery = savedWordsFilter,
                        savedWords = savedWords,
                        totalSavedCount = totalSavedCount,
                        onFilterQueryChange = onSavedWordsFilterChange,
                        onReopenWord = { savedWord ->
                            isInlineSearchVisible = false
                            onReopenSavedWord(savedWord)
                        },
                        onRemoveWord = onRemoveSavedWord,
                        maxListHeight = maxScrollableContentHeight,
                        fillAvailableHeight = isDesktopOrFreeform,
                        modifier = sectionModifier
                    )
                }

                PopupSection.DICTIONARIES -> {
                    DictionariesManageSection(
                        dictionaries = dictionaries,
                        isImporting = importStatus.isImporting,
                        onImportDictionaryClick = ::launchDictionaryFilePicker,
                        onDeleteDictionary = onDeleteDictionary,
                        maxListHeight = maxScrollableContentHeight,
                        fillAvailableHeight = isDesktopOrFreeform,
                        modifier = sectionModifier
                    )
                }

                PopupSection.SEARCH -> {
                    AnimatedVisibility(visible = isInlineSearchVisible) {
                        CompactInlineSearchField(
                            query = query,
                            focusRequester = focusRequester,
                            onQueryChange = { newText ->
                                copiedFeedback = false
                                onQueryChange(newText)
                            },
                            onSubmitSearch = {
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                if (query.isNotBlank()) {
                                    isInlineSearchVisible = false
                                }
                            },
                            onClearOrClose = {
                                if (query.isNotEmpty()) {
                                    copiedFeedback = false
                                    onQueryChange("")
                                } else {
                                    isInlineSearchVisible = false
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                }
                            },
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    if (dictionaries.size > 1) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 6.dp)
                        ) {
                            item {
                                FilterChip(
                                    selected = selectedDictionaryId == null,
                                    onClick = { onSelectDictionary(null) },
                                    shape = CircleShape,
                                    label = { Text(stringResource(R.string.filter_all_dictionaries)) }
                                )
                            }
                            items(dictionaries, key = { it.id }) { dict ->
                                FilterChip(
                                    selected = selectedDictionaryId == dict.id,
                                    onClick = { onSelectDictionary(dict.id) },
                                    shape = CircleShape,
                                    label = {
                                        Text(
                                            text = dict.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }

                    when {
                        query.isBlank() -> {
                            val suggestionsModifier = if (isDesktopOrFreeform) {
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState())
                            } else {
                                Modifier.fillMaxWidth()
                            }
                            Box(modifier = suggestionsModifier) {
                                QuickSuggestionsSection(
                                    suggestions = results,
                                    savedWordKeys = savedWordKeys,
                                    onSelectSuggestion = { word ->
                                        isInlineSearchVisible = false
                                        keyboardController?.hide()
                                        focusManager.clearFocus()
                                        onSelectTermImmediate(word)
                                    },
                                    onToggleSaveSuggestion = onToggleSaveWord
                                )
                            }
                        }

                        isSearching && results.isEmpty() -> {
                            Box(
                                modifier = sectionModifier.padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(26.dp))
                            }
                        }

                        results.isEmpty() -> {
                            Box(
                                modifier = sectionModifier,
                                contentAlignment = Alignment.Center
                            ) {
                                PopupEmptyState(query = query)
                            }
                        }

                        else -> {
                            val entry = results.first()
                            val isSaved = DictionaryViewModel.savedKey(
                                entry.headword,
                                entry.dictionaryTitle
                            ) in savedWordKeys
                            val entrySourceLanguage = dictionaries
                                .firstOrNull { it.id == entry.dictionaryId }
                                ?.sourceLanguage

                            PopupEntryDetails(
                                entry = entry,
                                isSaved = isSaved,
                                isReadOnlySelection = isReadOnlySelection,
                                copiedFeedback = copiedFeedback,
                                maxDefinitionHeight = maxScrollableContentHeight,
                                fillAvailableHeight = isDesktopOrFreeform,
                                modifier = sectionModifier,
                                onToggleSave = { onToggleSaveWord(entry) },
                                onBwordClick = { targetWord ->
                                    copiedFeedback = false
                                    isInlineSearchVisible = false
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    onSelectTermImmediate(targetWord)
                                },
                                onCopyClick = {
                                    onCopyEntry(entry)
                                    copiedFeedback = true
                                },
                                onPronounceClick = {
                                    onPronounceEntry(entry.headword, entrySourceLanguage)
                                },
                                onReplaceClick = {
                                    onReplaceSelectedText(entry.headword)
                                }
                            )
                        }
                    }
                }
            }
    }

    if (isDesktopOrFreeform) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            shape = RectangleShape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                content = cardContent
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = ::requestDismiss
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .widthIn(min = 320.dp, max = 460.dp)
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = {}
                    ),
                shape = RoundedCornerShape(POPUP_CARD_CORNER_RADIUS),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .padding(16.dp),
                    content = cardContent
                )
            }
        }
    }

    if (showAboutDialog) {
        AbdictAboutDialog(
            onOpenFeedback = {
                showAboutDialog = false
                showFeedbackDialog = true
            },
            onDismiss = { showAboutDialog = false }
        )
    }

    if (showFeedbackDialog) {
        AbdictFeedbackDialog(
            dictionaries = dictionaries,
            onDismiss = { showFeedbackDialog = false }
        )
    }
}

@Composable
private fun PopupTopBar(
    dynamicColorEnabled: Boolean,
    cardOpacity: Float,
    isWindowBlurSupported: Boolean,
    onOpenSavedWords: () -> Unit,
    onOpenDictionaries: () -> Unit,
    onToggleDynamicColor: () -> Unit,
    onCardOpacityChange: (Float) -> Unit,
    onImportDictionary: () -> Unit,
    onOpenFeedback: () -> Unit,
    onOpenAbout: () -> Unit,
    onClose: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            ABdictLogoIcon(
                size = 30.dp,
                cornerRadius = 9.dp
            )
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.menu_more_options),
                        modifier = Modifier.size(20.dp)
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.widthIn(min = 240.dp, max = 280.dp)
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.nav_saved_words)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Star, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenSavedWords()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.nav_dictionaries)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.AutoStories, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenDictionaries()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_import_dictionary)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.FileOpen, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onImportDictionary()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_toggle_dynamic_color)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = null,
                                tint = if (dynamicColorEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        trailingIcon = if (dynamicColorEnabled) {
                            { Icon(imageVector = Icons.Default.Check, contentDescription = null) }
                        } else {
                            null
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleDynamicColor()
                        }
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // Controle rápido de opacidade (95% a 100%, padrão 98%) com fallback 100% opaco quando blur não é suportado
                    val displayPercent = if (isWindowBlurSupported) {
                        (cardOpacity * 100f).roundToInt()
                    } else {
                        100
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Opacity,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.menu_card_opacity_label, displayPercent),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Slider(
                            value = if (isWindowBlurSupported) cardOpacity else 1.0f,
                            onValueChange = onCardOpacityChange,
                            enabled = isWindowBlurSupported,
                            valueRange = DictionaryViewModel.MIN_CARD_OPACITY..DictionaryViewModel.MAX_CARD_OPACITY,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (!isWindowBlurSupported) {
                            Text(
                                text = stringResource(R.string.menu_blur_fallback_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_report_bug_feedback)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Outlined.BugReport, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenFeedback()
                        }
                    )

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_about)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Outlined.Info, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenAbout()
                        }
                    )
                }
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.cd_close_popup),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ImportStatusBanner(
    importStatus: ImportUiStatus,
    modifier: Modifier = Modifier
) {
    val progressFraction = importStatus.progressFraction
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = importStatus.message
                        ?: stringResource(R.string.builtin_dict_indexing_start),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (importStatus.isImporting && progressFraction != null) {
                    Text(
                        text = "${(progressFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (importStatus.isImporting) {
                Spacer(modifier = Modifier.height(6.dp))
                if (progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickSuggestionsSection(
    suggestions: List<DictionarySearchResult>,
    savedWordKeys: Set<String>,
    onSelectSuggestion: (String) -> Unit,
    onToggleSaveSuggestion: (DictionarySearchResult) -> Unit
) {
    if (suggestions.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.quick_suggestions_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            suggestions.take(8).forEach { entry ->
                val isSaved = DictionaryViewModel.savedKey(
                    entry.headword,
                    entry.dictionaryTitle
                ) in savedWordKeys

                AssistChip(
                    onClick = { onSelectSuggestion(entry.headword) },
                    shape = CircleShape,
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        labelColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { onToggleSaveSuggestion(entry) },
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = if (isSaved) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = stringResource(
                                    if (isSaved) R.string.cd_remove_saved_word else R.string.cd_save_word
                                ),
                                tint = if (isSaved) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    },
                    label = {
                        Text(
                            text = entry.headword,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun CompactInlineSearchField(
    query: String,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearOrClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.weight(1f)
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
            IconButton(
                onClick = onClearOrClose,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Clear,
                    contentDescription = stringResource(R.string.cd_clear_search),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PopupEntryDetails(
    entry: DictionarySearchResult,
    isSaved: Boolean,
    isReadOnlySelection: Boolean,
    copiedFeedback: Boolean,
    maxDefinitionHeight: Dp = 260.dp,
    fillAvailableHeight: Boolean = false,
    modifier: Modifier = Modifier,
    onToggleSave: () -> Unit,
    onBwordClick: (String) -> Unit,
    onCopyClick: () -> Unit,
    onPronounceClick: () -> Unit,
    onReplaceClick: () -> Unit
) {
    val outerModifier = if (fillAvailableHeight) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .wrapContentHeight()
    }
    Column(modifier = outerModifier) {
        val scrollModifier = if (fillAvailableHeight) {
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        } else {
            Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .heightIn(max = maxDefinitionHeight)
                .verticalScroll(rememberScrollState())
        }
        Column(modifier = scrollModifier) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = entry.headword,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    entry.phonetic?.takeIf { it.isNotBlank() }?.let { phonetic ->
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = phonetic,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(start = 4.dp)
                ) {
                    IconButton(
                        onClick = onCopyClick,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (copiedFeedback) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = stringResource(
                                if (copiedFeedback) R.string.popup_copied_feedback else R.string.popup_copy_definition
                            ),
                            tint = if (copiedFeedback) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = onPronounceClick,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = stringResource(R.string.cd_pronounce_word),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = onToggleSave,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = stringResource(
                                if (isSaved) R.string.cd_remove_saved_word else R.string.cd_save_word
                            ),
                            tint = if (isSaved) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                entry.partOfSpeech?.takeIf { it.isNotBlank() }?.let { pos ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                    ) {
                        Text(
                            text = pos,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = entry.dictionaryTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            val htmlBody = entry.definitionHtml?.takeIf { it.isNotBlank() }
            val highlightBg = MaterialTheme.colorScheme.primaryContainer
            val highlightFg = MaterialTheme.colorScheme.onPrimaryContainer

            when {
                htmlBody != null -> {
                    BabylonHtmlText(
                        html = htmlBody,
                        onBwordClick = onBwordClick,
                        style = MaterialTheme.typography.bodyMedium,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        linkColor = MaterialTheme.colorScheme.primary
                    )
                }

                !entry.matchedSnippet.isNullOrBlank() && entry.matchedSnippet.contains('[') -> {
                    Text(
                        text = rememberHighlightedFtsSnippet(
                            snippet = entry.matchedSnippet,
                            highlightBackground = highlightBg,
                            highlightForeground = highlightFg
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                else -> {
                    Text(
                        text = entry.definition,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            entry.examples?.takeIf { it.isNotBlank() }?.let { examples ->
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "“$examples”",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            entry.etymology?.takeIf { it.isNotBlank() }?.let { etym ->
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
                Text(
                    text = stringResource(R.string.etymology_prefix, etym),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!isReadOnlySelection) {
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onReplaceClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.FindReplace,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.popup_replace_text, entry.headword),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PopupEmptyState(query: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.SearchOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.popup_no_results_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.popup_no_results_subtitle, query),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFCBD5E1)
@Composable
private fun PopupBabylonHtmlPreview() {
    DictExpressiveTheme(darkTheme = false, dynamicColor = false) {
        PopupTranslateOverlay(
            activeSection = PopupSection.SEARCH,
            query = "casa",
            savedWordsFilter = "",
            dictionaries = emptyList(),
            selectedDictionaryId = null,
            results = listOf(
                DictionarySearchResult(
                    id = 1L,
                    dictionaryId = 1L,
                    dictionaryTitle = "Babylon PT-EN",
                    headword = "casa",
                    phonetic = "/ˈka.zɐ/",
                    partOfSpeech = "subst.",
                    definition = "house; see also moradia.",
                    definitionHtml = "<font color=\"#000080\"><b>house</b></font>; see also <a href=\"bword://moradia\">moradia</a>.",
                    examples = null,
                    synonyms = "lar",
                    etymology = null,
                    matchedSnippet = null,
                    relevanceScore = -6.8
                )
            ),
            savedWords = emptyList(),
            totalSavedCount = 1,
            savedWordKeys = setOf("casa|babylon pt-en"),
            isSearching = false,
            isReadOnlySelection = true,
            dynamicColorEnabled = true,
            cardOpacity = 0.98f,
            isWindowBlurSupported = true,
            autoFocusSearchToken = 0L,
            importStatus = ImportUiStatus(),
            onSelectSection = {},
            onQueryChange = {},
            onSavedWordsFilterChange = {},
            onSelectTermImmediate = {},
            onToggleSaveWord = {},
            onRemoveSavedWord = {},
            onReopenSavedWord = {},
            onSelectDictionary = {},
            onDeleteDictionary = {},
            onToggleDynamicColor = {},
            onCardOpacityChange = {},
            onImportUri = { _, _ -> },
            onDismissImportMessage = {},
            onCopyEntry = {},
            onReplaceSelectedText = {},
            onDismiss = {}
        )
    }
}

@Preview(
    widthDp = 1024,
    heightDp = 600,
    name = "Tablet Landscape",
    showBackground = true,
    backgroundColor = 0xFFF5F1E6
)
@Composable
private fun PopupTabletLandscapePreview() {
    DictExpressiveTheme(darkTheme = true, dynamicColor = false) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            // Simula página de e-book com texto escuro atrás do overlay do Compose
            Text(
                text = "Throughout history, human civilization has evolved through shared knowledge, " +
                    "libraries, and written language. ".repeat(40),
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFF1F1D1A),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
            )
            PopupTranslateOverlay(
                activeSection = PopupSection.SEARCH,
                query = "civilization",
                savedWordsFilter = "",
                dictionaries = emptyList(),
                selectedDictionaryId = null,
                results = listOf(
                    DictionarySearchResult(
                        id = 2L,
                        dictionaryId = 1L,
                        dictionaryTitle = "Open English WordNet 2025",
                        headword = "civilization",
                        phonetic = "/ˌsɪv.ə.laɪˈzeɪ.ʃən/",
                        partOfSpeech = "noun",
                        definition = "A society in an advanced state of social development, with complex legal, political, and cultural organizations.",
                        definitionHtml = null,
                        examples = "The ancient civilization of Alexandria built one of the greatest libraries of antiquity.",
                        synonyms = null,
                        etymology = null,
                        matchedSnippet = null,
                        relevanceScore = -9.4
                    )
                ),
                savedWords = emptyList(),
                totalSavedCount = 3,
                savedWordKeys = emptySet(),
                isSearching = false,
                isReadOnlySelection = true,
                dynamicColorEnabled = false,
                cardOpacity = 1.0f,
                isWindowBlurSupported = false,
                autoFocusSearchToken = 0L,
                importStatus = ImportUiStatus(),
                onSelectSection = {},
                onQueryChange = {},
                onSavedWordsFilterChange = {},
                onSelectTermImmediate = {},
                onToggleSaveWord = {},
                onRemoveSavedWord = {},
                onReopenSavedWord = {},
                onSelectDictionary = {},
                onDeleteDictionary = {},
                onToggleDynamicColor = {},
                onCardOpacityChange = {},
                onImportUri = { _, _ -> },
                onDismissImportMessage = {},
                onCopyEntry = {},
                onReplaceSelectedText = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(
    name = "Samsung DeX Freeform",
    widthDp = 420,
    heightDp = 320,
    showBackground = true
)
@Composable
private fun PopupSamsungDexFreeformPreview() {
    DictExpressiveTheme(darkTheme = true, dynamicColor = false) {
        PopupTranslateOverlay(
            activeSection = PopupSection.SEARCH,
            query = "civilization",
            savedWordsFilter = "",
            dictionaries = emptyList(),
            selectedDictionaryId = null,
            results = listOf(
                DictionarySearchResult(
                    id = 3L,
                    dictionaryId = 1L,
                    dictionaryTitle = "Open English WordNet 2025",
                    headword = "civilization",
                    phonetic = "/ˌsɪv.ə.laɪˈzeɪ.ʃən/",
                    partOfSpeech = "noun",
                    definition = "A society in an advanced state of social development, with complex legal, political, and cultural organizations.",
                    definitionHtml = null,
                    examples = "The ancient civilization of Alexandria built one of the greatest libraries of antiquity.",
                    synonyms = null,
                    etymology = null,
                    matchedSnippet = null,
                    relevanceScore = -9.4
                )
            ),
            savedWords = emptyList(),
            totalSavedCount = 3,
            savedWordKeys = emptySet(),
            isSearching = false,
            isReadOnlySelection = true,
            dynamicColorEnabled = false,
            cardOpacity = 1.0f,
            isWindowBlurSupported = false,
            isDesktopOrFreeform = true,
            autoFocusSearchToken = 0L,
            importStatus = ImportUiStatus(),
            onSelectSection = {},
            onQueryChange = {},
            onSavedWordsFilterChange = {},
            onSelectTermImmediate = {},
            onToggleSaveWord = {},
            onRemoveSavedWord = {},
            onReopenSavedWord = {},
            onSelectDictionary = {},
            onDeleteDictionary = {},
            onToggleDynamicColor = {},
            onCardOpacityChange = {},
            onImportUri = { _, _ -> },
            onDismissImportMessage = {},
            onCopyEntry = {},
            onReplaceSelectedText = {},
            onDismiss = {}
        )
    }
}
