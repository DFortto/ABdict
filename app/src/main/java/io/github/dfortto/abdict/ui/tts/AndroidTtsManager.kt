// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import io.github.dfortto.abdict.data.SafeLog
import java.util.Locale

enum class TtsSpeakResult {
    SPOKEN,
    INITIALIZING,
    LANGUAGE_NOT_SUPPORTED,
    UNAVAILABLE
}

/**
 * Gerenciador de pronúncia nativo via Android [TextToSpeech] com inicialização preguiçosa
 * (não bloqueia o `onCreate()` da Activity), seleção automática de idioma e limpeza completa
 * no ciclo de vida para evitar vazamento de memória.
 */
class AndroidTtsManager(context: Context) {

    private enum class EngineState {
        IDLE,
        INITIALIZING,
        READY,
        UNAVAILABLE
    }

    private val appContext = context.applicationContext
    private var textToSpeech: TextToSpeech? = null
    private var state: EngineState = EngineState.IDLE
    private var isShutdown: Boolean = false
    private var pendingSpeech: Pair<String, String?>? = null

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
            return
        }

        if (status != TextToSpeech.SUCCESS) {
            state = EngineState.UNAVAILABLE
            pendingSpeech = null
            SafeLog.w("TextToSpeech initialization failed with status=$status")
            return
        }

        state = EngineState.READY
        val tts = textToSpeech
        if (tts != null) {
            applyBestLocale(tts, requestedLocale = Locale.US)
        }

        val queued = pendingSpeech
        pendingSpeech = null
        if (queued != null) {
            speak(queued.first, queued.second)
        }
    }

    @Synchronized
    fun speak(text: String, languageHint: String? = null): TtsSpeakResult {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || isShutdown) {
            return TtsSpeakResult.UNAVAILABLE
        }

        return when (state) {
            EngineState.IDLE -> {
                pendingSpeech = cleaned to languageHint
                startInitializationLocked()
                if (state == EngineState.UNAVAILABLE) {
                    TtsSpeakResult.UNAVAILABLE
                } else {
                    TtsSpeakResult.INITIALIZING
                }
            }

            EngineState.INITIALIZING -> {
                pendingSpeech = cleaned to languageHint
                TtsSpeakResult.INITIALIZING
            }

            EngineState.UNAVAILABLE -> TtsSpeakResult.UNAVAILABLE

            EngineState.READY -> {
                val tts = textToSpeech ?: return TtsSpeakResult.UNAVAILABLE
                val targetLocale = resolveLocale(languageHint)
                if (!applyBestLocale(tts, targetLocale)) {
                    return TtsSpeakResult.LANGUAGE_NOT_SUPPORTED
                }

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
        state = EngineState.UNAVAILABLE
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
    }

    private fun applyBestLocale(tts: TextToSpeech, requestedLocale: Locale): Boolean {
        val candidates = linkedSetOf(
            requestedLocale,
            Locale.US,
            Locale.UK,
            Locale.getDefault()
        )
        for (locale in candidates) {
            val status = runCatching { tts.setLanguage(locale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (status != TextToSpeech.LANG_MISSING_DATA &&
                status != TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                return true
            }
        }
        return false
    }

    companion object {
        internal fun resolveLocale(
            languageHint: String?,
            defaultLocale: Locale = Locale.US
        ): Locale {
            val normalized = languageHint
                ?.trim()
                ?.replace('_', '-')
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() && it != "und" && it != "auto" }
                ?: return defaultLocale

            return when {
                normalized == "en-gb" || normalized == "en-uk" || normalized == "uk" -> Locale.UK
                normalized == "en" || normalized == "en-us" || normalized == "english" -> Locale.US
                normalized == "pt" || normalized == "pt-br" || normalized == "portuguese" ->
                    Locale.forLanguageTag("pt-BR")
                normalized == "pt-pt" -> Locale.forLanguageTag("pt-PT")
                normalized == "es" || normalized == "spanish" -> Locale.forLanguageTag("es")
                normalized == "fr" || normalized == "french" -> Locale.FRENCH
                normalized == "de" || normalized == "german" -> Locale.GERMAN
                normalized == "it" || normalized == "italian" -> Locale.ITALIAN
                normalized == "ja" || normalized == "japanese" -> Locale.JAPANESE
                normalized == "ko" || normalized == "korean" -> Locale.KOREAN
                normalized == "zh" || normalized == "chinese" -> Locale.SIMPLIFIED_CHINESE
                else -> {
                    val parsed = Locale.forLanguageTag(normalized)
                    if (parsed.language.isNotBlank()) parsed else defaultLocale
                }
            }
        }
    }
}
