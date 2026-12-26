// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.popup

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.SafeLog
import io.github.dfortto.abdict.data.export.SavedWordsCsvExporter
import io.github.dfortto.abdict.data.local.entity.HighlightColor
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.ui.theme.DictExpressiveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private val HIGHLIGHT_ORDER = listOf(
    HighlightColor.YELLOW,
    HighlightColor.GREEN,
    HighlightColor.BLUE,
    HighlightColor.PINK
)

private val PICKER_OPTIONS = listOf(
    HighlightColor.YELLOW,
    HighlightColor.GREEN,
    HighlightColor.BLUE,
    HighlightColor.PINK,
    HighlightColor.NONE
)

private fun HighlightColor.markerBackgroundColor(isDarkTheme: Boolean): Color = when (this) {
    HighlightColor.NONE -> Color.Transparent
    HighlightColor.YELLOW -> if (isDarkTheme) Color(0x59FBC02D) else Color(0xA6FFF176)
    HighlightColor.GREEN -> if (isDarkTheme) Color(0x5966BB6A) else Color(0xB3B9F6CA)
    HighlightColor.BLUE -> if (isDarkTheme) Color(0x594FC3F7) else Color(0x9981D4FA)
    HighlightColor.PINK -> if (isDarkTheme) Color(0x59F06292) else Color(0x99FF80AB)
}

private fun HighlightColor.swatchDotColor(): Color = when (this) {
    HighlightColor.NONE -> Color.Transparent
    HighlightColor.YELLOW -> Color(0xFFFBC02D)
    HighlightColor.GREEN -> Color(0xFF4CAF50)
    HighlightColor.BLUE -> Color(0xFF29B6F6)
    HighlightColor.PINK -> Color(0xFFEC407A)
}

@Composable
private fun HighlightColor.displayName(): String = when (this) {
    HighlightColor.NONE -> stringResource(R.string.highlight_color_none)
    HighlightColor.YELLOW -> stringResource(R.string.highlight_color_yellow)
    HighlightColor.GREEN -> stringResource(R.string.highlight_color_green)
    HighlightColor.BLUE -> stringResource(R.string.highlight_color_blue)
    HighlightColor.PINK -> stringResource(R.string.highlight_color_pink)
}

/**
 * Aba/Lista de "Palavras Salvas" (Favoritos) com busca reativa, marca-texto colorido
 * sobre o título da palavra, filtro discreto por cor, remoção individual e reabertura imediata.
 */
@Composable
fun SavedWordsSection(
    filterQuery: String,
    savedWords: List<SavedWordEntity>,
    totalSavedCount: Int,
    onFilterQueryChange: (String) -> Unit,
    onReopenWord: (SavedWordEntity) -> Unit,
    onRemoveWord: (Long) -> Unit,
    onHighlightColorChange: (Long, HighlightColor) -> Unit = { _, _ -> },
    maxListHeight: Dp = 330.dp,
    fillAvailableHeight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val csvWordHeader = stringResource(R.string.csv_header_word)
    val csvMeaningHeader = stringResource(R.string.csv_header_meaning)
    val exportErrorMessage = stringResource(R.string.saved_words_export_error)
    val exportEmptyMessage = stringResource(R.string.saved_words_export_empty)

    var selectedColorFilter by remember { mutableStateOf<HighlightColor?>(null) }
    var pendingExportSnapshot by remember { mutableStateOf<List<SavedWordEntity>>(emptyList()) }

    val hasAnyHighlightedWord = remember(savedWords) {
        savedWords.any { it.resolvedHighlightColor != HighlightColor.NONE }
    }

    LaunchedEffect(hasAnyHighlightedWord) {
        if (!hasAnyHighlightedWord && selectedColorFilter != null) {
            selectedColorFilter = null
        }
    }

    val displayedWords = remember(savedWords, selectedColorFilter) {
        val activeFilter = selectedColorFilter
        if (activeFilter == null) {
            savedWords
        } else {
            savedWords.filter { it.resolvedHighlightColor == activeFilter }
        }
    }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val wordsToExport = pendingExportSnapshot
        pendingExportSnapshot = emptyList()
        if (uri == null || wordsToExport.isEmpty()) return@rememberLauncherForActivityResult

        coroutineScope.launch {
            val exportedCount = runCatching {
                withContext(Dispatchers.IO) {
                    val outputStream = context.contentResolver.openOutputStream(uri)
                        ?: error("Unable to open OutputStream for CSV export")
                    outputStream.use { stream ->
                        SavedWordsCsvExporter.writeCsv(
                            savedWords = wordsToExport,
                            outputStream = stream,
                            wordHeader = csvWordHeader,
                            meaningHeader = csvMeaningHeader
                        )
                    }
                    wordsToExport.size
                }
            }.onFailure { throwable ->
                SafeLog.e("Falha ao exportar palavras salvas em CSV.", throwable)
            }.getOrNull()

            val feedback = if (exportedCount != null) {
                resources.getString(R.string.saved_words_export_success, exportedCount)
            } else {
                exportErrorMessage
            }
            Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (totalSavedCount > 0 || filterQuery.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = onFilterQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.saved_words_search_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (filterQuery.isNotEmpty()) {
                            IconButton(onClick = { onFilterQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.cd_clear_search)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape
                )

                FilledTonalIconButton(
                    onClick = {
                        if (displayedWords.isEmpty()) {
                            Toast.makeText(context, exportEmptyMessage, Toast.LENGTH_SHORT).show()
                        } else {
                            pendingExportSnapshot = displayedWords
                            csvExportLauncher.launch(SavedWordsCsvExporter.defaultFileName())
                        }
                    },
                    enabled = displayedWords.isNotEmpty(),
                    modifier = Modifier.size(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileDownload,
                        contentDescription = stringResource(R.string.cd_export_saved_words_csv),
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            if (hasAnyHighlightedWord) {
                Spacer(modifier = Modifier.height(8.dp))
                HighlightColorFilterRow(
                    selectedColor = selectedColorFilter,
                    onSelectColor = { tapped ->
                        selectedColorFilter = if (selectedColorFilter == tapped) null else tapped
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }

        when {
            totalSavedCount == 0 -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 22.dp, horizontal = 12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(50.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.saved_words_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.saved_words_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            displayedWords.isEmpty() -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                ) {
                    val emptyLabel = if (selectedColorFilter != null && filterQuery.isBlank()) {
                        stringResource(
                            R.string.saved_words_no_filter_matches,
                            selectedColorFilter!!.displayName()
                        )
                    } else {
                        stringResource(R.string.saved_words_no_filter_matches, filterQuery)
                    }
                    Text(
                        text = emptyLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            else -> {
                val listModifier = if (fillAvailableHeight) {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxListHeight)
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 4.dp),
                    modifier = listModifier
                ) {
                    items(displayedWords, key = { it.id }) { item ->
                        SavedWordItemCard(
                            savedWord = item,
                            onClick = { onReopenWord(item) },
                            onDelete = { onRemoveWord(item.id) },
                            onSelectHighlightColor = { color ->
                                onHighlightColorChange(item.id, color)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HighlightColorFilterRow(
    selectedColor: HighlightColor?,
    onSelectColor: (HighlightColor?) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = if (selectedColor == null) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            border = if (selectedColor == null) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
            modifier = Modifier.clickable(role = Role.Button) { onSelectColor(null) }
        ) {
            Text(
                text = stringResource(R.string.filter_all_dictionaries),
                style = MaterialTheme.typography.labelSmall,
                color = if (selectedColor == null) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        HIGHLIGHT_ORDER.forEach { color ->
            val isSelected = selectedColor == color
            val colorLabel = color.displayName()
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(color.swatchDotColor())
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = CircleShape
                    )
                    .semantics { contentDescription = colorLabel }
                    .clickable(role = Role.Button) { onSelectColor(color) }
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.Black.copy(alpha = 0.85f),
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedWordItemCard(
    savedWord: SavedWordEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onSelectHighlightColor: (HighlightColor) -> Unit
) {
    val currentLocale = LocalLocale.current.platformLocale
    val formattedDate = remember(savedWord.savedAtEpochMillis, currentLocale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, currentLocale)
            .format(Date(savedWord.savedAtEpochMillis))
    }
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val activeHighlight = savedWord.resolvedHighlightColor
    var pickerExpanded by remember { mutableStateOf(false) }

    OutlinedCard(
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val wordModifier = if (activeHighlight != HighlightColor.NONE) {
                        Modifier
                            .background(
                                color = activeHighlight.markerBackgroundColor(isDarkTheme),
                                shape = RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    } else {
                        Modifier
                    }

                    Text(
                        text = savedWord.word,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = wordModifier
                    )

                    savedWord.partOfSpeech?.takeIf { it.isNotBlank() }?.let { pos ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = pos,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (savedWord.dictionaryTitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = savedWord.dictionaryTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = savedWord.definitionSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = stringResource(R.string.saved_word_date_label, formattedDate),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                Box {
                    IconButton(
                        onClick = { pickerExpanded = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        if (activeHighlight == HighlightColor.NONE) {
                            Icon(
                                imageVector = Icons.Outlined.BorderColor,
                                contentDescription = stringResource(R.string.cd_highlight_word_color),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            val desc = stringResource(R.string.cd_highlight_word_color)
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(activeHighlight.swatchDotColor())
                                    .border(
                                        width = 1.5.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape
                                    )
                                    .semantics { contentDescription = desc }
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = pickerExpanded,
                        onDismissRequest = { pickerExpanded = false }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            PICKER_OPTIONS.forEach { option ->
                                val isCurrent = activeHighlight == option
                                val optionLabel = option.displayName()
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (option == HighlightColor.NONE) {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            } else {
                                                option.swatchDotColor()
                                            }
                                        )
                                        .border(
                                            width = if (isCurrent) 2.dp else 1.dp,
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = CircleShape
                                        )
                                        .semantics { contentDescription = optionLabel }
                                        .clickable(role = Role.Button) {
                                            pickerExpanded = false
                                            onSelectHighlightColor(option)
                                        }
                                ) {
                                    when {
                                        option == HighlightColor.NONE -> {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }

                                        isCurrent -> {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = Color.Black.copy(alpha = 0.85f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_saved_word),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun previewHighlightedWords(): List<SavedWordEntity> = listOf(
    SavedWordEntity(
        id = 1L,
        word = "polity",
        dictionaryTitle = "Open English WordNet 2025",
        partOfSpeech = "noun",
        definitionSummary = "A politically organized unit; a form or process of civil government or constitution.",
        savedAtEpochMillis = 1_765_580_000_000L,
        highlightColor = HighlightColor.PINK.name
    ),
    SavedWordEntity(
        id = 2L,
        word = "friendship",
        dictionaryTitle = "Open English WordNet 2025",
        partOfSpeech = "noun",
        definitionSummary = "The state of being friends; a relationship of mutual affection between people.",
        savedAtEpochMillis = 1_765_576_400_000L,
        highlightColor = HighlightColor.YELLOW.name
    ),
    SavedWordEntity(
        id = 3L,
        word = "nectariferous",
        dictionaryTitle = "Open English WordNet 2025",
        partOfSpeech = "adjective",
        definitionSummary = "Producing or secreting nectar, especially of flowers attracting pollinators.",
        savedAtEpochMillis = 1_765_572_800_000L,
        highlightColor = HighlightColor.GREEN.name
    ),
    SavedWordEntity(
        id = 4L,
        word = "alexandria",
        dictionaryTitle = "Open English WordNet 2025",
        partOfSpeech = "noun",
        definitionSummary = "Historic Mediterranean port city renowned for its ancient library and lighthouse.",
        savedAtEpochMillis = 1_765_569_200_000L,
        highlightColor = HighlightColor.BLUE.name
    )
)

@Preview(
    name = "Saved Words Highlights - Light Mode",
    widthDp = 400,
    heightDp = 620,
    showBackground = true
)
@Composable
private fun SavedWordsHighlightsLightPreview() {
    DictExpressiveTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            val words = previewHighlightedWords()
            SavedWordsSection(
                filterQuery = "",
                savedWords = words,
                totalSavedCount = words.size,
                onFilterQueryChange = {},
                onReopenWord = {},
                onRemoveWord = {},
                onHighlightColorChange = { _, _ -> },
                maxListHeight = 480.dp,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(
    name = "Saved Words Highlights - Dark Mode",
    widthDp = 400,
    heightDp = 620,
    showBackground = true
)
@Composable
private fun SavedWordsHighlightsDarkPreview() {
    DictExpressiveTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            val words = previewHighlightedWords()
            SavedWordsSection(
                filterQuery = "",
                savedWords = words,
                totalSavedCount = words.size,
                onFilterQueryChange = {},
                onReopenWord = {},
                onRemoveWord = {},
                onHighlightColorChange = { _, _ -> },
                maxListHeight = 480.dp,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
