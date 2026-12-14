// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.popup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity

/**
 * Seção de gerenciamento de dicionários instalados com suporte direto à importação
 * (`.bgl`, `.ld2`, `.tar.bz2`/`.ifo` e `.tsv`) e reordenação por arrastar e soltar
 * (drag-and-drop nativo na alça lateral esquerda) definindo a prioridade na exibição.
 */
@Composable
fun DictionariesManageSection(
    dictionaries: List<DictionaryEntity>,
    isImporting: Boolean,
    onImportDictionaryClick: () -> Unit,
    onOpenDownloadCatalogClick: () -> Unit = {},
    onToggleDictionaryEnabled: (Long, Boolean) -> Unit = { _, _ -> },
    onDeleteDictionary: (Long) -> Unit,
    onReorderDictionaries: (List<Long>) -> Unit = {},
    modifier: Modifier = Modifier,
    maxListHeight: Dp = 290.dp,
    fillAvailableHeight: Boolean = false
) {
    val hapticFeedback = LocalHapticFeedback.current
    val lazyListState = rememberLazyListState()

    var localDictionaries by remember { mutableStateOf(dictionaries) }
    var draggedDictionaryId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(dictionaries) {
        if (draggedDictionaryId == null) {
            localDictionaries = dictionaries
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Button(
            onClick = onImportDictionaryClick,
            enabled = !isImporting,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.FileOpen,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.dictionaries_import_button),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        FilledTonalButton(
            onClick = onOpenDownloadCatalogClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.dictionaries_download_free_button),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (localDictionaries.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp, horizontal = 12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.AutoStories,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.dictionaries_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.dictionaries_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val canReorder = localDictionaries.size > 1 && !isImporting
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
                state = lazyListState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 4.dp),
                modifier = listModifier
            ) {
                itemsIndexed(
                    items = localDictionaries,
                    key = { _, dict -> dict.id }
                ) { _, dict ->
                    val isDragging = draggedDictionaryId == dict.id
                    val itemModifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffsetY else 0f
                        }
                        .then(if (isDragging) Modifier else Modifier.animateItem())

                    OutlinedCard(
                        shape = MaterialTheme.shapes.medium,
                        elevation = CardDefaults.outlinedCardElevation(
                            defaultElevation = if (isDragging) 8.dp else 0.dp
                        ),
                        border = if (isDragging) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            CardDefaults.outlinedCardBorder()
                        },
                        modifier = itemModifier
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, top = 12.dp, bottom = 12.dp, end = 6.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(width = 32.dp, height = 44.dp)
                                    .pointerInput(dict.id, canReorder) {
                                        if (!canReorder) return@pointerInput
                                        detectDragGestures(
                                            onDragStart = {
                                                draggedDictionaryId = dict.id
                                                dragOffsetY = 0f
                                                hapticFeedback.performHapticFeedback(
                                                    HapticFeedbackType.LongPress
                                                )
                                            },
                                            onDragEnd = {
                                                val orderedIds = localDictionaries.map { it.id }
                                                draggedDictionaryId = null
                                                dragOffsetY = 0f
                                                onReorderDictionaries(orderedIds)
                                            },
                                            onDragCancel = {
                                                draggedDictionaryId = null
                                                dragOffsetY = 0f
                                                localDictionaries = dictionaries
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount.y

                                                val activeId = draggedDictionaryId ?: return@detectDragGestures
                                                val currentIndex = localDictionaries.indexOfFirst { it.id == activeId }
                                                if (currentIndex < 0) return@detectDragGestures

                                                val visibleItems = lazyListState.layoutInfo.visibleItemsInfo
                                                val currentInfo = visibleItems.firstOrNull { it.key == activeId }
                                                    ?: return@detectDragGestures
                                                val currentCenter = currentInfo.offset + (currentInfo.size / 2f) + dragOffsetY

                                                val targetIndex = when {
                                                    dragOffsetY > 0f && currentIndex < localDictionaries.lastIndex -> {
                                                        val nextItem = visibleItems.firstOrNull {
                                                            it.index == currentIndex + 1
                                                        }
                                                        val nextMid = nextItem?.let { it.offset + it.size / 2f }
                                                            ?: (currentInfo.offset + currentInfo.size * 1.5f)
                                                        if (currentCenter > nextMid) currentIndex + 1 else null
                                                    }
                                                    dragOffsetY < 0f && currentIndex > 0 -> {
                                                        val prevItem = visibleItems.firstOrNull {
                                                            it.index == currentIndex - 1
                                                        }
                                                        val prevMid = prevItem?.let { it.offset + it.size / 2f }
                                                            ?: (currentInfo.offset - currentInfo.size * 0.5f)
                                                        if (currentCenter < prevMid) currentIndex - 1 else null
                                                    }
                                                    else -> null
                                                }

                                                if (targetIndex != null) {
                                                    val swappedInfo = visibleItems.firstOrNull { it.index == targetIndex }
                                                    val stepDelta = swappedInfo?.let {
                                                        (it.offset - currentInfo.offset).toFloat()
                                                    } ?: ((targetIndex - currentIndex) * currentInfo.size.toFloat())

                                                    val updated = localDictionaries.toMutableList()
                                                    val moved = updated.removeAt(currentIndex)
                                                    updated.add(targetIndex, moved)
                                                    localDictionaries = updated
                                                    dragOffsetY -= stepDelta
                                                    hapticFeedback.performHapticFeedback(
                                                        HapticFeedbackType.TextHandleMove
                                                    )
                                                }
                                            }
                                        )
                                    }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = stringResource(R.string.cd_reorder_dictionary),
                                    tint = if (isDragging) {
                                        MaterialTheme.colorScheme.primary
                                    } else if (canReorder) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .alpha(if (dict.isEnabled) 1f else 0.5f)
                            ) {
                                Text(
                                    text = dict.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(
                                        R.string.dictionary_entry_count_format,
                                        dict.entryCount,
                                        dict.sourceLanguage,
                                        dict.targetLanguage
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                dict.author?.takeIf { it.isNotBlank() }?.let { author ->
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = author,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                dict.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                val toggleDescription = stringResource(
                                    R.string.cd_toggle_dictionary_enabled,
                                    dict.title
                                )
                                Switch(
                                    checked = dict.isEnabled,
                                    onCheckedChange = { enabled ->
                                        onToggleDictionaryEnabled(dict.id, enabled)
                                    },
                                    enabled = draggedDictionaryId == null,
                                    modifier = Modifier
                                        .scale(0.82f)
                                        .semantics { contentDescription = toggleDescription }
                                )

                                IconButton(
                                    onClick = { onDeleteDictionary(dict.id) },
                                    enabled = !isImporting && draggedDictionaryId == null,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete_dictionary),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
