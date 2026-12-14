// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.catalog.CatalogDictionary
import io.github.dfortto.abdict.data.catalog.CatalogDownloadState
import io.github.dfortto.abdict.data.catalog.CatalogFilter
import io.github.dfortto.abdict.data.catalog.CatalogSource
import io.github.dfortto.abdict.data.catalog.DictionaryCatalogUiState
import io.github.dfortto.abdict.data.catalog.FreeDictDownloadPhase
import io.github.dfortto.abdict.data.catalog.sortAndFilterCatalog
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.ui.components.ABdictLogoIcon
import io.github.dfortto.abdict.ui.popup.CatalogFilterChipRow
import io.github.dfortto.abdict.ui.popup.CatalogMetadataBadgesRow
import io.github.dfortto.abdict.ui.popup.CatalogPartialWarningBanner
import io.github.dfortto.abdict.ui.popup.shouldFillStandaloneWindow
import io.github.dfortto.abdict.ui.theme.DictExpressiveTheme
import kotlin.math.roundToInt

enum class OnboardingStep {
    WELCOME,
    CATALOG
}

private val ONBOARDING_MAX_WIDTH = 520.dp
private val ONBOARDING_CORNER_RADIUS = 24.dp

/**
 * Tutorial/onboarding inicial exibido apenas na primeira abertura pelo launcher
 * (`hasCompletedOnboarding == false`). Nunca bloqueia invocações via `ACTION_PROCESS_TEXT`.
 */
@Composable
fun OnboardingScreen(
    catalogState: DictionaryCatalogUiState,
    installedDictionaries: List<DictionaryEntity>,
    completedDownloadsCount: Int,
    isImporting: Boolean,
    isDesktopOrFreeform: Boolean = false,
    isEmbeddedInCallerTask: Boolean = false,
    initialStep: OnboardingStep = OnboardingStep.WELCOME,
    onLoadCatalog: (forceRefresh: Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onDownloadSingle: (CatalogDictionary) -> Unit,
    onDownloadBatch: (List<CatalogDictionary>) -> Unit,
    onCancelDownload: () -> Unit,
    onCompleteOnboarding: () -> Unit
) {
    var currentStep by remember { mutableStateOf(initialStep) }
    var selectedFilter by remember { mutableStateOf(CatalogFilter.POPULAR) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }

    BackHandler {
        if (currentStep == OnboardingStep.CATALOG) {
            currentStep = OnboardingStep.WELCOME
        } else {
            onCompleteOnboarding()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val fillWindow = shouldFillStandaloneWindow(
            isDesktopOrFreeform = isDesktopOrFreeform,
            isEmbeddedInCallerTask = isEmbeddedInCallerTask,
            maxWidth = maxWidth,
            maxHeight = maxHeight
        )
        val maxCardHeight = (maxHeight * 0.88f).coerceAtLeast(320.dp)
        val maxCatalogListHeight = (maxHeight * 0.44f).coerceIn(180.dp, 380.dp)

        val contentBlock: @Composable () -> Unit = {
            when (currentStep) {
                OnboardingStep.WELCOME -> {
                    OnboardingWelcomeStep(
                        onOpenCatalog = {
                            currentStep = OnboardingStep.CATALOG
                            onLoadCatalog(false)
                        },
                        onSkip = onCompleteOnboarding
                    )
                }

                OnboardingStep.CATALOG -> {
                    OnboardingCatalogStep(
                        catalogState = catalogState,
                        installedDictionaries = installedDictionaries,
                        completedDownloadsCount = completedDownloadsCount,
                        isImporting = isImporting,
                        selectedFilter = selectedFilter,
                        selectedIds = selectedIds,
                        maxListHeight = maxCatalogListHeight,
                        fillAvailableHeight = fillWindow,
                        onSelectFilter = { selectedFilter = it },
                        onSearchQueryChange = onSearchQueryChange,
                        onToggleSelection = { id ->
                            selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                        },
                        onDownloadSelected = { entries ->
                            selectedIds = emptySet()
                            onDownloadBatch(entries)
                        },
                        onDownloadSingle = { entry ->
                            selectedIds = selectedIds - entry.id
                            onDownloadSingle(entry)
                        },
                        onCancelDownload = onCancelDownload,
                        onRetryOrRefresh = { onLoadCatalog(true) },
                        onBack = { currentStep = OnboardingStep.WELCOME },
                        onContinue = onCompleteOnboarding,
                        onSkip = onCompleteOnboarding
                    )
                }
            }
        }

        if (fillWindow) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                shape = RectangleShape,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 0.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    contentBlock()
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 20.dp)
                        .widthIn(min = 320.dp, max = ONBOARDING_MAX_WIDTH)
                        .fillMaxWidth()
                        .heightIn(max = maxCardHeight)
                        .wrapContentHeight(),
                    shape = RoundedCornerShape(ONBOARDING_CORNER_RADIUS),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shadowElevation = 8.dp
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp)
                    ) {
                        contentBlock()
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingWelcomeStep(
    onOpenCatalog: () -> Unit,
    onSkip: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(onClick = onSkip) {
                Text(text = stringResource(R.string.onboarding_skip))
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        ABdictLogoIcon(
            size = 64.dp,
            cornerRadius = 18.dp
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = stringResource(R.string.onboarding_welcome_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.onboarding_welcome_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Spacer(modifier = Modifier.height(22.dp))

        Button(
            onClick = onOpenCatalog,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.onboarding_action_download_dictionaries),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedButton(
            onClick = onSkip,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.onboarding_skip))
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun OnboardingCatalogStep(
    catalogState: DictionaryCatalogUiState,
    installedDictionaries: List<DictionaryEntity>,
    completedDownloadsCount: Int,
    isImporting: Boolean,
    selectedFilter: CatalogFilter,
    selectedIds: Set<String>,
    maxListHeight: Dp,
    fillAvailableHeight: Boolean,
    onSelectFilter: (CatalogFilter) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onDownloadSelected: (List<CatalogDictionary>) -> Unit,
    onDownloadSingle: (CatalogDictionary) -> Unit,
    onCancelDownload: () -> Unit,
    onRetryOrRefresh: () -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onSkip: () -> Unit
) {
    val systemLocale = LocalLocale.current.platformLocale
    val displayedEntries = remember(
        catalogState.entries,
        catalogState.searchQuery,
        selectedFilter,
        systemLocale
    ) {
        sortAndFilterCatalog(
            entries = catalogState.filteredEntries,
            locale = systemLocale,
            filter = selectedFilter
        )
    }

    val isDownloadingOrIndexing = catalogState.activeDownload != null || isImporting
    val selectableSelectedEntries = remember(selectedIds, catalogState.entries, installedDictionaries) {
        catalogState.entries.filter { entry ->
            entry.id in selectedIds && !entry.matchesInstalled(installedDictionaries)
        }
    }
    val canContinue = completedDownloadsCount > 0 || isDownloadingOrIndexing

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_onboarding_back),
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = stringResource(R.string.onboarding_catalog_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onRetryOrRefresh,
                enabled = !catalogState.isLoading,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.cd_catalog_refresh),
                    modifier = Modifier.size(19.dp)
                )
            }
            TextButton(
                onClick = onSkip,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(text = stringResource(R.string.onboarding_skip))
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Busca rápida por idioma ou fonte
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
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
                    if (catalogState.searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.catalog_search_placeholder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = catalogState.searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (catalogState.searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchQueryChange("") },
                        modifier = Modifier.size(26.dp)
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

        Spacer(modifier = Modifier.height(8.dp))

        // Chips: Popular, Bilingual, Monolingual, All
        CatalogFilterChipRow(
            selectedFilter = selectedFilter,
            onSelectFilter = onSelectFilter
        )

        if (catalogState.failedSources.isNotEmpty() && catalogState.entries.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            CatalogPartialWarningBanner(failedSources = catalogState.failedSources)
        }

        Spacer(modifier = Modifier.height(8.dp))

        val listModifier = if (fillAvailableHeight) {
            Modifier
                .fillMaxWidth()
                .weight(1f)
        } else {
            Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = maxListHeight)
        }

        when {
            catalogState.isLoading && catalogState.entries.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = listModifier.padding(vertical = 24.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.catalog_loading_multi_source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            catalogState.errorMessage != null && catalogState.entries.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = listModifier.padding(vertical = 18.dp, horizontal = 12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.onboarding_offline_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(onClick = onRetryOrRefresh) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.catalog_try_again))
                        }
                        OutlinedButton(onClick = onSkip) {
                            Text(text = stringResource(R.string.onboarding_skip))
                        }
                    }
                }
            }

            displayedEntries.isEmpty() -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = listModifier.padding(vertical = 20.dp, horizontal = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.catalog_no_matches, catalogState.searchQuery),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 4.dp),
                    modifier = listModifier
                ) {
                    items(
                        items = displayedEntries,
                        key = { it.id }
                    ) { entry ->
                        OnboardingCatalogItemCard(
                            entry = entry,
                            isInstalled = entry.matchesInstalled(installedDictionaries),
                            isSelected = entry.id in selectedIds,
                            isQueued = entry.id in catalogState.queuedIds,
                            activeDownload = catalogState.activeDownload,
                            isAnyDownloadRunning = isDownloadingOrIndexing,
                            onToggleSelect = { onToggleSelection(entry.id) },
                            onDownloadClick = { onDownloadSingle(entry) },
                            onCancelClick = onCancelDownload
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (selectableSelectedEntries.isNotEmpty() && !isDownloadingOrIndexing) {
            Button(
                onClick = { onDownloadSelected(selectableSelectedEntries) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        R.string.onboarding_download_selected_count,
                        selectableSelectedEntries.size
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onSkip,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_skip),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onContinue,
                enabled = canContinue,
                modifier = Modifier.weight(1.4f)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_continue_to_app),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OnboardingCatalogItemCard(
    entry: CatalogDictionary,
    isInstalled: Boolean,
    isSelected: Boolean,
    isQueued: Boolean,
    activeDownload: CatalogDownloadState?,
    isAnyDownloadRunning: Boolean,
    onToggleSelect: () -> Unit,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    val currentDownload = activeDownload?.takeIf { it.dictionaryId == entry.id }
    val isDownloadingThis = currentDownload != null
    val canToggleCheck = !isInstalled && !isDownloadingThis && !isQueued && !isAnyDownloadRunning

    OutlinedCard(
        shape = MaterialTheme.shapes.medium,
        border = if (isSelected && canToggleCheck) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canToggleCheck) {
                    Modifier.clickable(onClick = onToggleSelect)
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, top = 8.dp, end = 10.dp, bottom = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = isSelected || isInstalled,
                    onCheckedChange = if (canToggleCheck) {
                        { onToggleSelect() }
                    } else {
                        null
                    },
                    enabled = canToggleCheck
                )

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    CatalogMetadataBadgesRow(entry = entry)
                }

                when {
                    isInstalled -> {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.catalog_status_installed),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    isDownloadingThis -> {
                        IconButton(
                            onClick = onCancelClick,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.catalog_action_cancel),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    isQueued -> {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(R.string.onboarding_status_queued),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    else -> {
                        IconButton(
                            onClick = onDownloadClick,
                            enabled = !isAnyDownloadRunning,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.catalog_action_download),
                                tint = if (!isAnyDownloadRunning) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            if (currentDownload != null) {
                Spacer(modifier = Modifier.height(6.dp))
                val fraction = currentDownload.progressFraction
                val statusLabel = when (currentDownload.phase) {
                    FreeDictDownloadPhase.DOWNLOADING -> {
                        if (fraction != null) {
                            stringResource(
                                R.string.catalog_status_downloading_percent,
                                (fraction * 100f).roundToInt()
                            )
                        } else {
                            stringResource(R.string.catalog_status_downloading)
                        }
                    }

                    FreeDictDownloadPhase.INDEXING -> {
                        if (currentDownload.indexedEntries > 0) {
                            stringResource(
                                R.string.catalog_status_indexing_count,
                                currentDownload.indexedEntries
                            )
                        } else {
                            stringResource(R.string.catalog_status_indexing)
                        }
                    }
                }
                Column(modifier = Modifier.padding(start = 10.dp)) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

private fun sampleOnboardingEntries(): List<CatalogDictionary> = listOf(
    CatalogDictionary(
        id = "wiktionary_en_pt",
        title = "English → Portuguese",
        sourceLang = "en",
        targetLang = "pt",
        isBilingual = true,
        sourceName = CatalogSource.WIKTIONARY.displayName,
        source = CatalogSource.WIKTIONARY,
        entryCount = null,
        sizeBytes = 36_700_160L,
        license = "CC BY-SA 4.0",
        downloadUrl = "https://github.com/xxyzz/wiktionary_stardict/releases/download/v1/en-pt.tar.zst",
        isPopular = true,
        popularRank = 0,
        searchText = "en-pt english portuguese wiktionary"
    ),
    CatalogDictionary(
        id = "readerdict_pt_pt",
        title = "Portuguese",
        sourceLang = "pt",
        targetLang = "pt",
        isBilingual = false,
        sourceName = CatalogSource.READER_DICT.displayName,
        source = CatalogSource.READER_DICT,
        entryCount = null,
        sizeBytes = null,
        license = "CC BY-SA / MIT",
        downloadUrl = "https://www.reader-dict.com/file/pt/dict-pt-pt.zip",
        isPopular = true,
        popularRank = 18,
        searchText = "pt portuguese reader.dict"
    ),
    CatalogDictionary(
        id = "freedict_eng_deu",
        title = "English → German",
        sourceLang = "eng",
        targetLang = "deu",
        isBilingual = true,
        sourceName = CatalogSource.FREEDICT.displayName,
        source = CatalogSource.FREEDICT,
        entryCount = 152_340,
        sizeBytes = 14_680_064L,
        license = "GPLv3",
        downloadUrl = "https://download.freedict.org/eng-deu.stardict.tar.xz",
        isPopular = true,
        popularRank = 6,
        searchText = "eng-deu english german freedict"
    )
)

@Preview(
    name = "Onboarding Phone - Step 1 Welcome",
    widthDp = 390,
    heightDp = 820,
    showBackground = true,
    backgroundColor = 0xFFE5E7EB
)
@Composable
private fun OnboardingPhoneWelcomePreview() {
    DictExpressiveTheme(darkTheme = true, dynamicColor = false) {
        OnboardingScreen(
            catalogState = DictionaryCatalogUiState(),
            installedDictionaries = emptyList(),
            completedDownloadsCount = 0,
            isImporting = false,
            initialStep = OnboardingStep.WELCOME,
            onLoadCatalog = {},
            onSearchQueryChange = {},
            onDownloadSingle = {},
            onDownloadBatch = {},
            onCancelDownload = {},
            onCompleteOnboarding = {}
        )
    }
}

@Preview(
    name = "Onboarding Phone - Step 2 Catalog",
    widthDp = 390,
    heightDp = 820,
    showBackground = true,
    backgroundColor = 0xFFE5E7EB
)
@Composable
private fun OnboardingPhoneCatalogPreview() {
    DictExpressiveTheme(darkTheme = true, dynamicColor = false) {
        OnboardingScreen(
            catalogState = DictionaryCatalogUiState(
                entries = sampleOnboardingEntries(),
                activeDownload = CatalogDownloadState(
                    dictionaryId = "wiktionary_en_pt",
                    title = "English → Portuguese",
                    phase = FreeDictDownloadPhase.DOWNLOADING,
                    progressFraction = 0.62f
                )
            ),
            installedDictionaries = emptyList(),
            completedDownloadsCount = 0,
            isImporting = true,
            initialStep = OnboardingStep.CATALOG,
            onLoadCatalog = {},
            onSearchQueryChange = {},
            onDownloadSingle = {},
            onDownloadBatch = {},
            onCancelDownload = {},
            onCompleteOnboarding = {}
        )
    }
}

@Preview(
    name = "Onboarding Tablet 10\" Landscape",
    widthDp = 1024,
    heightDp = 640,
    showBackground = true,
    backgroundColor = 0xFFF5F1E6
)
@Composable
private fun OnboardingTabletLandscapePreview() {
    DictExpressiveTheme(darkTheme = false, dynamicColor = false) {
        OnboardingScreen(
            catalogState = DictionaryCatalogUiState(
                entries = sampleOnboardingEntries()
            ),
            installedDictionaries = emptyList(),
            completedDownloadsCount = 1,
            isImporting = false,
            initialStep = OnboardingStep.CATALOG,
            onLoadCatalog = {},
            onSearchQueryChange = {},
            onDownloadSingle = {},
            onDownloadBatch = {},
            onCancelDownload = {},
            onCompleteOnboarding = {}
        )
    }
}
