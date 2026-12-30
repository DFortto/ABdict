// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.tts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import io.github.dfortto.abdict.data.SafeLog
import io.github.dfortto.abdict.data.catalog.FreeDictLanguageNames
import java.util.Locale

enum class TtsSpeakResult {
    SPOKEN,
    INITIALIZING,
    LANGUAGE_NOT_SUPPORTED,
    UNAVAILABLE
}

/**
 * Destino resolvido para a pronúncia de uma palavra, preservando a voz customizada por dicionário
 * (quando selecionada e disponível) ou a voz/sotaque configurados pelo usuário no sistema.
 */
internal sealed interface TtsTarget {
    /**
     * Aplica uma voz específica escolhida pelo usuário para o dicionário atual (`voice.name`).
     */
    data class UseCustomVoice(val voiceName: String) : TtsTarget

    /**
     * Preserva/restaura a voz padrão configurada pelo usuário (`tts.defaultVoice`)
     * sem sobrescrever o idioma do motor com um locale fixo.
     */
    data object UseDefaultVoice : TtsTarget

    /**
     * Aplica um [Locale] específico para esta fala (ex.: `Locale.getDefault()` quando o motor
     * não informa `defaultVoice`, ou um idioma estrangeiro diferente do padrão do usuário).
     */
    data class UseLocale(val locale: Locale) : TtsTarget
}

/**
 * Abstração mínima do motor de TTS usada internamente para aplicar [TtsTarget] de forma segura
 * e permitir testes unitários determinísticos de troca e restauração de voz.
 */
internal interface TtsVoiceController {
    fun getDefaultVoiceLocale(): Locale?
    fun applyDefaultVoice(): Boolean
    fun applyVoiceByName(voiceName: String): Boolean = false
    fun isLanguageAvailable(locale: Locale): Boolean
    fun applyLocale(locale: Locale): Boolean
}

/**
 * Gerenciador de pronúncia nativo via Android [TextToSpeech] com inicialização preguiçosa
 * (não bloqueia o `onCreate()` da Activity), respeito à voz/sotaque padrão configurados pelo
 * usuário no sistema e limpeza completa no ciclo de vida para evitar vazamento de memória.
 */
class AndroidTtsManager(context: Context) {

    private enum class EngineState {
        IDLE,
        INITIALIZING,
        READY,
        UNAVAILABLE
    }

    private data class PendingSpeechRequest(
        val text: String,
        val languageHint: String?,
        val preferredVoiceName: String?
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var textToSpeech: TextToSpeech? = null
    private var state: EngineState = EngineState.IDLE
    private var isShutdown: Boolean = false
    private var pendingSpeech: PendingSpeechRequest? = null
    private val pendingVoicesCallbacks = mutableListOf<(TtsVoicesLoadState, List<TtsVoiceOption>) -> Unit>()
    private var hasOverriddenDefaultVoice: Boolean = false

    private fun startInitializationLocked() {
        if (state != EngineState.IDLE || isShutdown) return
        state = EngineState.INITIALIZING
        try {
            textToSpeech = TextToSpeech(appContext) { status ->
                onEngineInitialized(status)
            }
        } catch (t: Throwable) {
            SafeLog.w("Failed to initialize Android TextToSpeech", t)
            state = EngineState.UNAVAILABLE
            pendingSpeech = null
            dispatchVoicesCallbacksLocked(TtsVoicesLoadState.UNAVAILABLE, emptyList())
        }
    }

    @Synchronized
    private fun onEngineInitialized(status: Int) {
        if (isShutdown) {
            runCatching {
                textToSpeech?.stop()
                textToSpeech?.shutdown()
            }
            textToSpeech = null
            dispatchVoicesCallbacksLocked(TtsVoicesLoadState.UNAVAILABLE, emptyList())
            return
        }

        if (status != TextToSpeech.SUCCESS) {
            state = EngineState.UNAVAILABLE
            pendingSpeech = null
            SafeLog.w("TextToSpeech initialization failed with status=$status")
            dispatchVoicesCallbacksLocked(TtsVoicesLoadState.UNAVAILABLE, emptyList())
            return
        }

        // Mantém a voz e o idioma padrão configurados pelo usuário no sistema sem sobrescrevê-los.
        state = EngineState.READY
        hasOverriddenDefaultVoice = false

        val voices = readInstalledVoiceOptionsLocked()
        dispatchVoicesCallbacksLocked(TtsVoicesLoadState.READY, voices)

        val queued = pendingSpeech
        pendingSpeech = null
        if (queued != null) {
            speak(
                text = queued.text,
                languageHint = queued.languageHint,
                preferredVoiceName = queued.preferredVoiceName
            )
        }
    }

    /**
     * Carrega a lista de vozes nativas instaladas no aparelho (inicializando o motor TTS sob
     * demanda se necessário) e notifica o callback na thread principal.
     */
    @Synchronized
    fun loadAvailableVoices(onLoaded: (TtsVoicesLoadState, List<TtsVoiceOption>) -> Unit) {
        if (isShutdown || state == EngineState.UNAVAILABLE) {
            mainHandler.post { onLoaded(TtsVoicesLoadState.UNAVAILABLE, emptyList()) }
            return
        }

        when (state) {
            EngineState.READY -> {
                val voices = readInstalledVoiceOptionsLocked()
                mainHandler.post { onLoaded(TtsVoicesLoadState.READY, voices) }
            }

            EngineState.IDLE -> {
                pendingVoicesCallbacks.add(onLoaded)
                startInitializationLocked()
            }

            EngineState.INITIALIZING -> {
                pendingVoicesCallbacks.add(onLoaded)
            }

            EngineState.UNAVAILABLE -> {
                mainHandler.post { onLoaded(TtsVoicesLoadState.UNAVAILABLE, emptyList()) }
            }
        }
    }

    @Synchronized
    fun previewVoice(voiceOption: TtsVoiceOption): TtsSpeakResult {
        val sampleWord = TtsVoiceCatalogBuilder.samplePreviewWord(voiceOption.locale)
        return speak(
            text = sampleWord,
            languageHint = voiceOption.baseLanguage,
            preferredVoiceName = voiceOption.voiceName
        )
    }

    @Synchronized
    fun speak(
        text: String,
        languageHint: String? = null,
        preferredVoiceName: String? = null
    ): TtsSpeakResult {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || isShutdown) {
            return TtsSpeakResult.UNAVAILABLE
        }

        return when (state) {
            EngineState.IDLE -> {
                pendingSpeech = PendingSpeechRequest(
                    text = cleaned,
                    languageHint = languageHint,
                    preferredVoiceName = preferredVoiceName
                )
                startInitializationLocked()
                if (state == EngineState.UNAVAILABLE) {
                    TtsSpeakResult.UNAVAILABLE
                } else {
                    TtsSpeakResult.INITIALIZING
                }
            }

            EngineState.INITIALIZING -> {
                pendingSpeech = PendingSpeechRequest(
                    text = cleaned,
                    languageHint = languageHint,
                    preferredVoiceName = preferredVoiceName
                )
                TtsSpeakResult.INITIALIZING
            }

            EngineState.UNAVAILABLE -> TtsSpeakResult.UNAVAILABLE

            EngineState.READY -> {
                val tts = textToSpeech ?: return TtsSpeakResult.UNAVAILABLE
                val controller = AndroidTextToSpeechController(tts)
                val systemLocale = Locale.getDefault()
                val applied = applyResolvedTarget(
                    controller = controller,
                    languageHint = languageHint,
                    preferredVoiceName = preferredVoiceName,
                    systemLocale = systemLocale,
                    wasOverridden = hasOverriddenDefaultVoice
                )
                if (!applied.success) {
                    return TtsSpeakResult.LANGUAGE_NOT_SUPPORTED
                }
                hasOverriddenDefaultVoice = applied.overriddenDefaultVoice

                try {
                    val result = tts.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, null)
                    if (result == TextToSpeech.SUCCESS) {
                        TtsSpeakResult.SPOKEN
                    } else {
                        TtsSpeakResult.UNAVAILABLE
                    }
                } catch (t: Throwable) {
                    SafeLog.w("TextToSpeech.speak failed", t)
                    TtsSpeakResult.UNAVAILABLE
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        pendingSpeech = null
        runCatching {
            textToSpeech?.stop()
        }
    }

    @Synchronized
    fun shutdown() {
        if (isShutdown) return
        isShutdown = true
        pendingSpeech = null
        pendingVoicesCallbacks.clear()
        hasOverriddenDefaultVoice = false
        state = EngineState.UNAVAILABLE
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
    }

    private fun readInstalledVoiceOptionsLocked(): List<TtsVoiceOption> {
        val tts = textToSpeech ?: return emptyList()
        val rawVoices = runCatching {
            tts.voices.orEmpty().mapNotNull { voice ->
                runCatching {
                    val locale = voice.locale ?: return@runCatching null
                    val name = voice.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@runCatching null
                    RawTtsVoice(
                        name = name,
                        locale = locale,
                        isNetworkConnectionRequired = voice.isNetworkConnectionRequired,
                        features = voice.features?.toSet().orEmpty()
                    )
                }.getOrNull()
            }
        }.getOrElse { err ->
            SafeLog.w("Failed to read TextToSpeech.voices", err)
            emptyList()
        }
        return TtsVoiceCatalogBuilder.buildVoiceOptions(rawVoices, displayLocale = Locale.getDefault())
    }

    private fun dispatchVoicesCallbacksLocked(
        loadState: TtsVoicesLoadState,
        voices: List<TtsVoiceOption>
    ) {
        if (pendingVoicesCallbacks.isEmpty()) return
        val callbacks = pendingVoicesCallbacks.toList()
        pendingVoicesCallbacks.clear()
        mainHandler.post {
            callbacks.forEach { cb -> cb(loadState, voices) }
        }
    }

    private class AndroidTextToSpeechController(
        private val tts: TextToSpeech
    ) : TtsVoiceController {

        private fun safeDefaultVoice(): Voice? {
            return runCatching { tts.defaultVoice }.getOrNull()
        }

        override fun getDefaultVoiceLocale(): Locale? {
            return runCatching { safeDefaultVoice()?.locale }.getOrNull()
        }

        override fun applyDefaultVoice(): Boolean {
            val defaultVoice = safeDefaultVoice() ?: return false
            val voiceStatus = runCatching { tts.setVoice(defaultVoice) }
                .getOrDefault(TextToSpeech.ERROR)
            if (voiceStatus == TextToSpeech.SUCCESS) {
                return true
            }
            val voiceLocale = runCatching { defaultVoice.locale }.getOrNull() ?: return false
            return applyLocale(voiceLocale)
        }

        override fun applyVoiceByName(voiceName: String): Boolean {
            val cleanedName = voiceName.trim()
            if (cleanedName.isEmpty()) return false
            val matchedVoice = runCatching {
                tts.voices.orEmpty().firstOrNull { candidate ->
                    candidate != null &&
                        candidate.name == cleanedName &&
                        TtsVoiceCatalogBuilder.isVoiceInstalled(candidate.features)
                }
            }.getOrNull() ?: return false

            val status = runCatching { tts.setVoice(matchedVoice) }
                .getOrDefault(TextToSpeech.ERROR)
            return status == TextToSpeech.SUCCESS
        }

        override fun isLanguageAvailable(locale: Locale): Boolean {
            val status = runCatching { tts.isLanguageAvailable(locale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            return status >= TextToSpeech.LANG_AVAILABLE
        }

        override fun applyLocale(locale: Locale): Boolean {
            val status = runCatching { tts.setLanguage(locale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (status >= TextToSpeech.LANG_AVAILABLE) {
                return true
            }
            if (locale.country.isNotBlank()) {
                val baseLang = normalizeLocaleBaseLanguage(locale) ?: return false
                val baseStatus = runCatching { tts.setLanguage(Locale.forLanguageTag(baseLang)) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                return baseStatus >= TextToSpeech.LANG_AVAILABLE
            }
            return false
        }
    }

    internal data class ApplyTargetOutcome(
        val success: Boolean,
        val overriddenDefaultVoice: Boolean,
        val target: TtsTarget
    )

    companion object {
        private val LANGUAGE_NAME_ALIASES: Map<String, String> = mapOf(
            "afrikaans" to "af",
            "arabic" to "ar",
            "bambara" to "bm",
            "bangla" to "bn",
            "bengali" to "bn",
            "bulgarian" to "bg",
            "catalan" to "ca",
            "chinese" to "zh",
            "croatian" to "hr",
            "czech" to "cs",
            "danish" to "da",
            "dari" to "fa",
            "dutch" to "nl",
            "english" to "en",
            "farsi" to "fa",
            "finnish" to "fi",
            "french" to "fr",
            "german" to "de",
            "greek" to "el",
            "hebrew" to "he",
            "hindi" to "hi",
            "hungarian" to "hu",
            "indonesian" to "id",
            "italian" to "it",
            "japanese" to "ja",
            "korean" to "ko",
            "latin" to "la",
            "mandarin" to "zh",
            "norwegian" to "no",
            "persian" to "fa",
            "polish" to "pl",
            "portuguese" to "pt",
            "prs" to "fa",
            "romanian" to "ro",
            "russian" to "ru",
            "serbian" to "sr",
            "slovak" to "sk",
            "somali" to "so",
            "spanish" to "es",
            "swedish" to "sv",
            "thai" to "th",
            "turkish" to "tr",
            "ukrainian" to "uk",
            "vietnamese" to "vi",
            "wolof" to "wo"
        )

        /**
         * Extrai e normaliza o idioma base ISO-639-1 (ex.: `"eng"` -> `"en"`, `"deu"` -> `"de"`,
         * `"por"` -> `"pt"`, `"en-GB"` -> `"en"`, `"English"` -> `"en"`). Retorna `null` quando o
         * idioma for ausente ou desconhecido (`null`, vazio, `"und"`, `"auto"`).
         */
        internal fun normalizeBaseLanguage(languageHint: String?): String? {
            val cleaned = languageHint
                ?.trim()
                ?.replace('_', '-')
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() && it != "und" && it != "auto" && it != "unknown" }
                ?: return null

            LANGUAGE_NAME_ALIASES[cleaned]?.let { return it }

            val primarySubtag = cleaned.substringBefore('-').trim()
            if (primarySubtag.isEmpty() || primarySubtag == "und" || primarySubtag == "auto") {
                return null
            }

            LANGUAGE_NAME_ALIASES[primarySubtag]?.let { return it }

            val iso1 = FreeDictLanguageNames.normalizeToIso1(primarySubtag)
            if (iso1.isBlank() || iso1 == "und") {
                return null
            }
            val parsed = Locale.forLanguageTag(iso1).language.lowercase(Locale.ROOT)
            return normalizeLegacyIso1(parsed.ifBlank { iso1 }).takeIf { it.isNotBlank() && it != "und" }
        }

        internal fun normalizeLocaleBaseLanguage(locale: Locale?): String? {
            val rawLanguage = locale?.language?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
                ?: return null
            val normalized = normalizeLegacyIso1(FreeDictLanguageNames.normalizeToIso1(rawLanguage))
            return normalized.takeIf { it.isNotBlank() && it != "und" }
        }

        private fun normalizeLegacyIso1(code: String): String = when (code) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            "prs" -> "fa"
            else -> code
        }

        /**
         * Resolve o alvo de voz/idioma seguindo a ordem de prioridade:
         * 1. Idioma do dicionário desconhecido/ausente -> preserva/restaura `tts.defaultVoice`.
         * 2. Voz padrão do TTS já está no mesmo idioma base -> preserva/aplica `tts.defaultVoice`
         *    (respeitando sotaque regional como `en-GB` e voz escolhida pelo usuário).
         * 3. Idioma do sistema/app está no mesmo idioma base e disponível no TTS -> usa `systemLocale`.
         * 4. Outro idioma -> aplica `Locale.forLanguageTag(targetLang)` somente para esta fala.
         */
        internal fun resolveTtsTarget(
            languageHint: String?,
            defaultVoiceLocale: Locale?,
            systemLocale: Locale = Locale.getDefault(),
            isLanguageAvailable: (Locale) -> Boolean = { true }
        ): TtsTarget {
            val targetLang = normalizeBaseLanguage(languageHint)
                ?: return TtsTarget.UseDefaultVoice

            val defaultVoiceLang = normalizeLocaleBaseLanguage(defaultVoiceLocale)
            if (defaultVoiceLang != null && defaultVoiceLang.equals(targetLang, ignoreCase = true)) {
                return TtsTarget.UseDefaultVoice
            }

            val systemLang = normalizeLocaleBaseLanguage(systemLocale)
            if (systemLang != null &&
                systemLang.equals(targetLang, ignoreCase = true) &&
                isLanguageAvailable(systemLocale)
            ) {
                return TtsTarget.UseLocale(systemLocale)
            }

            return TtsTarget.UseLocale(Locale.forLanguageTag(targetLang))
        }

        internal fun applyResolvedTarget(
            controller: TtsVoiceController,
            languageHint: String?,
            preferredVoiceName: String? = null,
            systemLocale: Locale = Locale.getDefault(),
            wasOverridden: Boolean = false
        ): ApplyTargetOutcome {
            // Prioridade 1: voz customizada salva para este dicionário (se ainda existir no aparelho).
            val cleanedPreferred = preferredVoiceName?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanedPreferred != null && controller.applyVoiceByName(cleanedPreferred)) {
                return ApplyTargetOutcome(
                    success = true,
                    overriddenDefaultVoice = true,
                    target = TtsTarget.UseCustomVoice(cleanedPreferred)
                )
            }

            // Prioridade 2: comportamento automático (tts.defaultVoice / idioma do sistema / idioma do dicionário).
            val defaultVoiceLocale = controller.getDefaultVoiceLocale()
            val target = resolveTtsTarget(
                languageHint = languageHint,
                defaultVoiceLocale = defaultVoiceLocale,
                systemLocale = systemLocale,
                isLanguageAvailable = { locale -> controller.isLanguageAvailable(locale) }
            )

            return when (target) {
                is TtsTarget.UseCustomVoice -> {
                    val applied = controller.applyVoiceByName(target.voiceName)
                    ApplyTargetOutcome(
                        success = applied,
                        overriddenDefaultVoice = applied || wasOverridden,
                        target = target
                    )
                }

                TtsTarget.UseDefaultVoice -> {
                    val restoredVoice = controller.applyDefaultVoice()
                    if (restoredVoice) {
                        ApplyTargetOutcome(
                            success = true,
                            overriddenDefaultVoice = false,
                            target = target
                        )
                    } else if (wasOverridden) {
                        // Se o motor não informar defaultVoice e a fala anterior trocou o idioma,
                        // restaura o locale do sistema para não ficar preso no idioma estrangeiro.
                        val restoredSystem = controller.isLanguageAvailable(systemLocale) &&
                            controller.applyLocale(systemLocale)
                        ApplyTargetOutcome(
                            success = true,
                            overriddenDefaultVoice = !restoredSystem,
                            target = target
                        )
                    } else {
                        // Idioma ausente/desconhecido sem defaultVoice exposto: mantém o motor intacto.
                        ApplyTargetOutcome(
                            success = true,
                            overriddenDefaultVoice = false,
                            target = target
                        )
                    }
                }

                is TtsTarget.UseLocale -> {
                    val applied = controller.applyLocale(target.locale)
                    ApplyTargetOutcome(
                        success = applied,
                        overriddenDefaultVoice = applied || wasOverridden,
                        target = target
                    )
                }
            }
        }
    }
}
