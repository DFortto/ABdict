// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.tts

import java.util.Locale

enum class TtsVoicesLoadState {
    LOADING,
    READY,
    UNAVAILABLE
}

/**
 * Representação pura (independente do framework Android) de uma voz retornada por `tts.voices`,
 * usada para filtragem, ordenação e testes unitários determinísticos.
 */
data class RawTtsVoice(
    val name: String,
    val locale: Locale,
    val isNetworkConnectionRequired: Boolean,
    val features: Set<String> = emptySet()
)

/**
 * Modelo pronto para exibição na UI do seletor de vozes TTS por dicionário.
 */
data class TtsVoiceOption(
    val voiceName: String,
    val locale: Locale,
    val baseLanguage: String?,
    val displayLabel: String,
    val duplicateGroupIndex: Int?,
    val variantCode: String?,
    val isOffline: Boolean
)

data class PartitionedTtsVoices(
    val matchingVoices: List<TtsVoiceOption>,
    val otherVoices: List<TtsVoiceOption>
)

object TtsVoiceCatalogBuilder {

    // Valor oficial de TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED (duplicado aqui para testes JVM puros).
    const val FEATURE_NOT_INSTALLED = "notInstalled"

    private val GENERIC_VOICE_TOKENS: Set<String> = setOf(
        "local",
        "network",
        "x",
        "language",
        "default",
        "tts",
        "voice",
        "multi"
    )

    private val PREVIEW_WORDS_BY_LANG: Map<String, String> = mapOf(
        "en" to "dictionary",
        "pt" to "dicionário",
        "es" to "diccionario",
        "fr" to "dictionnaire",
        "de" to "Wörterbuch",
        "it" to "dizionario",
        "ru" to "словарь",
        "ja" to "辞書",
        "ko" to "사전",
        "zh" to "词典",
        "ar" to "قاموس",
        "hi" to "शब्दकोश",
        "bn" to "অভিধান",
        "bm" to "daɲɛgafe",
        "fa" to "فرهنگ",
        "nl" to "woordenboek",
        "so" to "qaamuus",
        "tr" to "sözlük",
        "id" to "kamus",
        "ms" to "kamus",
        "el" to "λεξικό",
        "he" to "מילון",
        "pl" to "słownik",
        "sv" to "ordbok",
        "uk" to "словник",
        "wo" to "baat"
    )

    fun isVoiceInstalled(features: Set<String>?): Boolean {
        if (features.isNullOrEmpty()) return true
        return FEATURE_NOT_INSTALLED !in features
    }

    /**
     * Filtra vozes indisponíveis (`KEY_FEATURE_NOT_INSTALLED`), monta rótulos amigáveis no idioma
     * atual do aparelho e gera índices/sufixos diferenciadores quando há múltiplas vozes para o
     * mesmo idioma/região (comum no Google TTS para `en-GB`, `en-US`, `pt-BR`, etc.).
     */
    fun buildVoiceOptions(
        rawVoices: Collection<RawTtsVoice>,
        displayLocale: Locale = Locale.getDefault()
    ): List<TtsVoiceOption> {
        val validVoices = rawVoices
            .asSequence()
            .filter { voice ->
                voice.name.isNotBlank() &&
                    voice.locale.language.isNotBlank() &&
                    isVoiceInstalled(voice.features)
            }
            .distinctBy { it.name }
            .toList()

        if (validVoices.isEmpty()) return emptyList()

        data class Draft(
            val raw: RawTtsVoice,
            val baseLanguage: String?,
            val displayLabel: String,
            val isOffline: Boolean,
            val variantCode: String?
        )

        val drafts = validVoices.map { raw ->
            val rawLabel = raw.locale.getDisplayName(displayLocale).trim()
            val formattedLabel = if (rawLabel.isNotEmpty()) {
                rawLabel.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(displayLocale) else ch.toString()
                }
            } else {
                raw.locale.toLanguageTag()
            }
            Draft(
                raw = raw,
                baseLanguage = AndroidTtsManager.normalizeLocaleBaseLanguage(raw.locale),
                displayLabel = formattedLabel,
                isOffline = !raw.isNetworkConnectionRequired,
                variantCode = extractCleanVariantCode(raw.name, raw.locale)
            )
        }

        val groupedByLabel = drafts.groupBy { it.displayLabel.lowercase(Locale.ROOT) }
        val options = ArrayList<TtsVoiceOption>(drafts.size)

        for ((_, group) in groupedByLabel) {
            val orderedGroup = group.sortedWith(
                compareByDescending<Draft> { it.isOffline }
                    .thenBy { it.raw.name.lowercase(Locale.ROOT) }
            )
            val hasMultiple = orderedGroup.size > 1
            orderedGroup.forEachIndexed { idx, draft ->
                options.add(
                    TtsVoiceOption(
                        voiceName = draft.raw.name,
                        locale = draft.raw.locale,
                        baseLanguage = draft.baseLanguage,
                        displayLabel = draft.displayLabel,
                        duplicateGroupIndex = if (hasMultiple) idx + 1 else null,
                        variantCode = if (hasMultiple) draft.variantCode else null,
                        isOffline = draft.isOffline
                    )
                )
            }
        }

        return options.sortedWith(VOICE_OPTION_COMPARATOR)
    }

    /**
     * Separa as vozes disponíveis entre:
     * - [PartitionedTtsVoices.matchingVoices]: vozes cujo idioma base corresponde ao idioma de
     *   origem do dicionário (com vozes offline antes das online);
     * - [PartitionedTtsVoices.otherVoices]: demais vozes instaladas no aparelho (offline antes de online).
     */
    fun partitionForDictionary(
        allVoices: List<TtsVoiceOption>,
        dictionarySourceLanguage: String?
    ): PartitionedTtsVoices {
        val targetLang = AndroidTtsManager.normalizeBaseLanguage(dictionarySourceLanguage)
        if (targetLang == null) {
            return PartitionedTtsVoices(
                matchingVoices = emptyList(),
                otherVoices = allVoices.sortedWith(VOICE_OPTION_COMPARATOR)
            )
        }

        val matching = ArrayList<TtsVoiceOption>()
        val others = ArrayList<TtsVoiceOption>()
        for (voice in allVoices) {
            if (voice.baseLanguage != null && voice.baseLanguage.equals(targetLang, ignoreCase = true)) {
                matching.add(voice)
            } else {
                others.add(voice)
            }
        }

        matching.sortWith(VOICE_OPTION_COMPARATOR)
        others.sortWith(VOICE_OPTION_COMPARATOR)
        return PartitionedTtsVoices(matchingVoices = matching, otherVoices = others)
    }

    fun samplePreviewWord(locale: Locale): String {
        val baseLang = AndroidTtsManager.normalizeLocaleBaseLanguage(locale)
        return PREVIEW_WORDS_BY_LANG[baseLang] ?: "Hello"
    }

    internal fun extractCleanVariantCode(voiceName: String, locale: Locale): String? {
        val langLower = locale.language.lowercase(Locale.ROOT)
        val countryLower = locale.country.lowercase(Locale.ROOT)
        val segments = voiceName
            .trim()
            .lowercase(Locale.ROOT)
            .split('-', '_', '#')
            .filter { token ->
                token.isNotEmpty() &&
                    token != langLower &&
                    token != countryLower &&
                    token !in GENERIC_VOICE_TOKENS
            }
        return segments.lastOrNull()?.takeIf { it.length in 2..12 }
    }

    private val VOICE_OPTION_COMPARATOR: Comparator<TtsVoiceOption> =
        compareByDescending<TtsVoiceOption> { it.isOffline }
            .thenBy { it.displayLabel.lowercase(Locale.ROOT) }
            .thenBy { it.duplicateGroupIndex ?: 0 }
            .thenBy { it.voiceName.lowercase(Locale.ROOT) }
}
