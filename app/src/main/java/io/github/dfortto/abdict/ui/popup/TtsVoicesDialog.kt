// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.popup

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.ui.tts.TtsVoiceCatalogBuilder
import io.github.dfortto.abdict.ui.tts.TtsVoiceOption
import io.github.dfortto.abdict.ui.tts.TtsVoicesLoadState

@Composable
internal fun TtsVoicesDialog(
    dictionaries: List<DictionaryEntity>,
    savedVoiceNamesByDictionary: Map<Long, String>,
    voicesLoadState: TtsVoicesLoadState,
    availableVoices: List<TtsVoiceOption>,
    onSelectVoice: (dictionaryId: Long, voiceName: String?) -> Unit,
    onPreviewVoice: (TtsVoiceOption) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedDictionaryId by remember { mutableStateOf<Long?>(null) }
    val selectedDictionary = remember(dictionaries, selectedDictionaryId) {
        dictionaries.firstOrNull { it.id == selectedDictionaryId }
    }
    val voicesByName = remember(availableVoices) {
        availableVoices.associateBy { it.voiceName }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(min = 300.dp, max = 420.dp)
                .fillMaxWidth()
                .heightIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Cabeçalho compacto do diálogo
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (selectedDictionary != null) {
                        IconButton(
                            onClick = { selectedDictionaryId = null },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_tts_voices_back),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = selectedDictionary?.title
                            ?: stringResource(R.string.tts_voices_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.about_close_button),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))

                if (selectedDictionary == null) {
                    DictionaryVoicesOverviewList(
                        dictionaries = dictionaries,
                        savedVoiceNamesByDictionary = savedVoiceNamesByDictionary,
                        voicesByName = voicesByName,
                        onSelectDictionary = { dictId -> selectedDictionaryId = dictId }
                    )
                } else {
                    DictionaryVoicePickerList(
                        dictionary = selectedDictionary,
                        selectedVoiceName = savedVoiceNamesByDictionary[selectedDictionary.id],
                        voicesLoadState = voicesLoadState,
                        availableVoices = availableVoices,
                        onSelectVoice = { voiceName ->
                            onSelectVoice(selectedDictionary.id, voiceName)
                        },
                        onPreviewVoice = onPreviewVoice
                    )
                }
            }
        }
    }
}

@Composable
private fun DictionaryVoicesOverviewList(
    dictionaries: List<DictionaryEntity>,
    savedVoiceNamesByDictionary: Map<Long, String>,
    voicesByName: Map<String, TtsVoiceOption>,
    onSelectDictionary: (Long) -> Unit
) {
    if (dictionaries.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.dictionaries_empty_title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(dictionaries, key = { it.id }) { dict ->
            val savedVoiceName = savedVoiceNamesByDictionary[dict.id]
            val matchedOption = savedVoiceName?.let { voicesByName[it] }
            val currentVoiceSubtitle = when {
                savedVoiceName == null -> stringResource(R.string.tts_voice_system_default)
                matchedOption != null -> buildVoiceSummaryLabel(matchedOption)
                else -> stringResource(R.string.tts_voice_system_default)
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectDictionary(dict.id) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = dict.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = currentVoiceSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (matchedOption != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DictionaryVoicePickerList(
    dictionary: DictionaryEntity,
    selectedVoiceName: String?,
    voicesLoadState: TtsVoicesLoadState,
    availableVoices: List<TtsVoiceOption>,
    onSelectVoice: (String?) -> Unit,
    onPreviewVoice: (TtsVoiceOption) -> Unit
) {
    val partitioned = remember(availableVoices, dictionary.sourceLanguage) {
        TtsVoiceCatalogBuilder.partitionForDictionary(
            allVoices = availableVoices,
            dictionarySourceLanguage = dictionary.sourceLanguage
        )
    }
    var showAllVoices by remember(dictionary.id) {
        mutableStateOf(partitioned.matchingVoices.isEmpty())
    }

    val isSavedVoiceStillAvailable = remember(selectedVoiceName, availableVoices) {
        selectedVoiceName != null && availableVoices.any { it.voiceName == selectedVoiceName }
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(bottom = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Primeira opção: System default (Automatic)
        item(key = "system_default") {
            val isSystemDefaultSelected = selectedVoiceName == null || !isSavedVoiceStillAvailable
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isSystemDefaultSelected) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectVoice(null) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    RadioButton(
                        selected = isSystemDefaultSelected,
                        onClick = { onSelectVoice(null) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.tts_voice_system_default_automatic),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        when {
            voicesLoadState == TtsVoicesLoadState.LOADING -> {
                item(key = "loading") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 18.dp)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.tts_voices_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            voicesLoadState == TtsVoicesLoadState.UNAVAILABLE || availableVoices.isEmpty() -> {
                item(key = "empty_or_unavailable") {
                    Text(
                        text = stringResource(R.string.tts_voices_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 16.dp)
                    )
                }
            }

            else -> {
                if (partitioned.matchingVoices.isNotEmpty()) {
                    item(key = "matching_header") {
                        Text(
                            text = stringResource(R.string.tts_voices_section_matching),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp)
                        )
                    }

                    items(partitioned.matchingVoices, key = { it.voiceName }) { voice ->
                        VoiceChoiceRow(
                            voice = voice,
                            selected = selectedVoiceName == voice.voiceName,
                            onSelect = { onSelectVoice(voice.voiceName) },
                            onPreview = { onPreviewVoice(voice) }
                        )
                    }
                }

                if (partitioned.otherVoices.isNotEmpty()) {
                    if (partitioned.matchingVoices.isNotEmpty()) {
                        item(key = "all_voices_toggle") {
                            TextButton(
                                onClick = { showAllVoices = !showAllVoices },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.tts_voices_section_all_count,
                                        partitioned.otherVoices.size
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (showAllVoices) {
                                        Icons.Default.ExpandLess
                                    } else {
                                        Icons.Default.ExpandMore
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        item(key = "all_voices_header") {
                            Text(
                                text = stringResource(R.string.tts_voices_section_all),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp)
                            )
                        }
                    }

                    if (showAllVoices || partitioned.matchingVoices.isEmpty()) {
                        items(partitioned.otherVoices, key = { it.voiceName }) { voice ->
                            VoiceChoiceRow(
                                voice = voice,
                                selected = selectedVoiceName == voice.voiceName,
                                onSelect = { onSelectVoice(voice.voiceName) },
                                onPreview = { onPreviewVoice(voice) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceChoiceRow(
    voice: TtsVoiceOption,
    selected: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit
) {
    val variantSubtitle = buildVoiceVariantSubtitle(voice)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
        ) {
            RadioButton(
                selected = selected,
                onClick = onSelect
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = voice.displayLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (variantSubtitle != null) {
                        Text(
                            text = variantSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (voice.isOffline) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ) {
                        Text(
                            text = stringResource(
                                if (voice.isOffline) {
                                    R.string.tts_voice_tag_offline
                                } else {
                                    R.string.tts_voice_tag_online
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (voice.isOffline) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            IconButton(
                onClick = onPreview,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(R.string.cd_tts_voice_preview),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun buildVoiceVariantSubtitle(voice: TtsVoiceOption): String? {
    val index = voice.duplicateGroupIndex ?: return null
    val base = stringResource(R.string.tts_voice_variant_number, index)
    val suffix = voice.variantCode
    return if (suffix != null) "$base · $suffix" else base
}

@Composable
private fun buildVoiceSummaryLabel(voice: TtsVoiceOption): String {
    val variant = buildVoiceVariantSubtitle(voice)
    return if (variant != null) {
        "${voice.displayLabel} ($variant)"
    } else {
        voice.displayLabel
    }
}
