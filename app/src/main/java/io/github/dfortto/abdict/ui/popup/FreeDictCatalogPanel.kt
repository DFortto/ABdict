// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.popup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import kotlin.math.roundToInt

/**
 * Painel integrado do catálogo multi-fonte (Wiktionary, reader.dict e FreeDict) dentro da aba
 * Dictionaries, com filtros rápidos (`Popular`, `Bilingual`, `Monolingual`, `All`), busca por
 * idioma, badges de fonte/licença/tamanho e progresso real de download e indexação FTS5.
 */
@Composable
fun FreeDictCatalogPanel(
    catalogState: DictionaryCatalogUiState,
    installedDictionaries: List<DictionaryEntity>,
    isImporting: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onRetryOrRefresh: () -> Unit,
    onDownloadEntry: (CatalogDictionary) -> Unit,
    onCancelDownload: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    maxListHeight: Dp = 320.dp,
    fillAvailableHeight: Boolean = false
) {
    val systemLocale = LocalLocale.current.platformLocale
    var selectedFilter by remember { mutableStateOf(CatalogFilter.POPULAR) }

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

    Column(modifier = modifier.fillMaxWidth()) {
        // Barra superior do catálogo: Voltar + Título + Atualizar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_catalog_back),
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = stringResource(R.string.catalog_title_multi_source),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onRetryOrRefresh,
                enabled = !catalogState.isLoading,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.cd_catalog_refresh),
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Campo de busca rápido por idioma ou fonte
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

        Spacer(modifier = Modifier.height(6.dp))

        // Chips de filtro rápido: Popular, Bilingual, Monolingual, All
        CatalogFilterChipRow(
            selectedFilter = selectedFilter,
            onSelectFilter = { selectedFilter = it }
        )

        if (catalogState.failedSources.isNotEmpty() && catalogState.entries.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            CatalogPartialWarningBanner(failedSources = catalogState.failedSources)
        }

        Spacer(modifier = Modifier.height(8.dp))

        val contentModifier = if (fillAvailableHeight) {
            Modifier
                .fillMaxWidth()
                .weight(1f)
        } else {
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxListHeight)
        }

        when {
            catalogState.isLoading && catalogState.entries.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = contentModifier.padding(vertical = 24.dp)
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
                    modifier = contentModifier.padding(vertical = 20.dp, horizontal = 12.dp)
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
                        text = catalogState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    FilledTonalButton(onClick = onRetryOrRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.catalog_try_again))
                    }
                }
            }

            displayedEntries.isEmpty() -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = contentModifier.padding(vertical = 20.dp, horizontal = 12.dp)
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
                    modifier = contentModifier
                ) {
                    items(
                        items = displayedEntries,
                        key = { it.id }
                    ) { entry ->
                        CatalogDictionaryItemCard(
                            entry = entry,
                            isInstalled = entry.matchesInstalled(installedDictionaries),
                            activeDownload = catalogState.activeDownload,
                            isAnyImportRunning = isImporting || catalogState.activeDownload != null,
                            onDownloadClick = { onDownloadEntry(entry) },
                            onCancelClick = onCancelDownload
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CatalogFilterChipRow(
    selectedFilter: CatalogFilter,
    onSelectFilter: (CatalogFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        item {
            FilterChip(
                selected = selectedFilter == CatalogFilter.POPULAR,
                onClick = { onSelectFilter(CatalogFilter.POPULAR) },
                shape = CircleShape,
                modifier = Modifier.height(32.dp),
                label = {
                    Text(
                        text = stringResource(R.string.onboarding_filter_popular),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
        item {
            FilterChip(
                selected = selectedFilter == CatalogFilter.BILINGUAL,
                onClick = { onSelectFilter(CatalogFilter.BILINGUAL) },
                shape = CircleShape,
                modifier = Modifier.height(32.dp),
                label = {
                    Text(
                        text = stringResource(R.string.onboarding_filter_bilingual),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
        item {
            FilterChip(
                selected = selectedFilter == CatalogFilter.MONOLINGUAL,
                onClick = { onSelectFilter(CatalogFilter.MONOLINGUAL) },
                shape = CircleShape,
                modifier = Modifier.height(32.dp),
                label = {
                    Text(
                        text = stringResource(R.string.catalog_filter_monolingual),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
        item {
            FilterChip(
                selected = selectedFilter == CatalogFilter.ALL,
                onClick = { onSelectFilter(CatalogFilter.ALL) },
                shape = CircleShape,
                modifier = Modifier.height(32.dp),
                label = {
                    Text(
                        text = stringResource(R.string.onboarding_filter_all),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
        }
    }
}

@Composable
internal fun CatalogPartialWarningBanner(
    failedSources: List<CatalogSource>,
    modifier: Modifier = Modifier
) {
    val failedNames = failedSources.joinToString(separator = ", ") { it.displayName }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = stringResource(R.string.catalog_partial_source_warning, failedNames),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogMetadataBadgesRow(
    entry: CatalogDictionary,
    modifier: Modifier = Modifier
) {
    val sourceBg = when (entry.source) {
        CatalogSource.WIKTIONARY -> MaterialTheme.colorScheme.primaryContainer
        CatalogSource.READER_DICT,
        CatalogSource.OPEN_STARDICT -> MaterialTheme.colorScheme.tertiaryContainer
        CatalogSource.FREEDICT -> MaterialTheme.colorScheme.secondaryContainer
    }
    val sourceFg = when (entry.source) {
        CatalogSource.WIKTIONARY -> MaterialTheme.colorScheme.onPrimaryContainer
        CatalogSource.READER_DICT,
        CatalogSource.OPEN_STARDICT -> MaterialTheme.colorScheme.onTertiaryContainer
        CatalogSource.FREEDICT -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val sizeMb = entry.formattedSizeMb()

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = sourceBg
        ) {
            Text(
                text = entry.sourceName,
                style = MaterialTheme.typography.labelSmall,
                color = sourceFg,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Text(
                text = entry.license,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        if (sizeMb != null) {
            Text(
                text = stringResource(R.string.catalog_size_mb_format, sizeMb),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (entry.isLargeDownload) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (entry.isLargeDownload) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }

        entry.entryCount?.takeIf { it > 0 }?.let { count ->
            Text(
                text = stringResource(R.string.catalog_entry_count_only_format, count),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

@Composable
private fun CatalogDictionaryItemCard(
    entry: CatalogDictionary,
    isInstalled: Boolean,
    activeDownload: CatalogDownloadState?,
    isAnyImportRunning: Boolean,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    val currentDownload = activeDownload?.takeIf { it.dictionaryId == entry.id }
    val isDownloadingThis = currentDownload != null

    OutlinedCard(
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    CatalogMetadataBadgesRow(entry = entry)
                }

                when {
                    isInstalled -> {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            border = BorderStroke(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
                        OutlinedButton(
                            onClick = onCancelClick,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.catalog_action_cancel),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }

                    else -> {
                        FilledTonalButton(
                            onClick = onDownloadClick,
                            enabled = !isAnyImportRunning,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.catalog_action_download),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (currentDownload != null) {
                Spacer(modifier = Modifier.height(8.dp))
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
